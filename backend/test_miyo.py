import concurrent.futures as futures
from io import BytesIO
from pathlib import Path
import secrets
import sqlite3
import tempfile
import time
import unittest
from unittest.mock import patch

import miyo


def chat():
    return {"messages": [{"role": "user", "content": "Anime suggestions?"}], "id": secrets.token_hex(16)}


class Gateway(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.db = Path(tmp.name) / "test.db"
        self.conn = sqlite3.connect(self.db)
        self.addCleanup(self.conn.close)
        miyo.init(self.conn)
        self.mock = patch("miyo.post", side_effect=self.response).start()
        self.addCleanup(patch.stopall)
        self.anilist = secrets.token_urlsafe(64)
        self.session = self.login()
        self.mock.reset_mock()

    def response(self, host, path, token, payload):
        if host == "graphql.anilist.co":
            self.assertEqual(token, self.anilist)
            return {"data": {"Viewer": {"id": 25}}}
        self.assertEqual((host, path, token), ("api.openai.com", "/v1/responses", "mock"))
        self.assertNotIn(self.anilist, str(payload))
        self.assertEqual(payload["model"], miyo.MODEL)
        self.assertEqual(payload["max_output_tokens"], 500)
        self.assertFalse(payload["store"])
        return {"status": "completed", "output": [{"type": "message", "content": [
            {"type": "output_text", "text": "Hello"}]}]}

    def call(self, obj, path="/v1/chat", token=None, key="mock", webhook=None):
        body = miyo.packed(obj)
        return miyo.dispatch({
            "PATH_INFO": path, "REQUEST_METHOD": "POST", "CONTENT_TYPE": "application/json",
            "CONTENT_LENGTH": str(len(body)), "wsgi.input": BytesIO(body),
            "HTTP_AUTHORIZATION": "Bearer " + (self.session if token is None else token)
        }, key, self.db, webhook)

    def login(self):
        return self.call({}, "/v1/session", self.anilist)["session"]

    def deny(self, code, *args, **kwargs):
        with self.assertRaises(miyo.Denied) as exc:
            self.call(*args, **kwargs)
        self.assertEqual(exc.exception.status, code)

    def test_disabled_and_unauthenticated_never_call_upstream(self):
        self.deny(503, {}, "/v1/session", self.anilist, None)
        self.deny(503, chat(), key=None)
        self.deny(401, chat(), token="invalid")
        self.deny(401, chat(), token=self.anilist)
        self.deny(401, chat(), token=secrets.token_urlsafe())
        self.deny(404, {}, "/v1/responses")
        self.mock.assert_not_called()

    def test_unverified_identity_and_session_expiry(self):
        self.mock.side_effect = None
        self.mock.return_value = {"data": {"Viewer": None}}
        self.deny(401, {}, "/v1/session", self.anilist)
        self.deny(400, {"uid": 25}, "/v1/session", self.anilist)
        with patch("time.time", return_value=time.time() + 901):
            self.deny(401, chat())
        self.assertEqual(self.mock.call_count, 1)

    def test_chat_recap_and_replay(self):
        payload = chat()
        self.assertEqual(self.call(payload), {"reply": "Hello"})
        self.deny(409, payload)
        recap = dict(id=secrets.token_hex(16), title="Pluto", unit="episode", progress=2)
        self.assertEqual(self.call(recap, "/v1/recap"), {"reply": "Hello"})
        self.assertEqual(self.mock.call_count, 2)
        self.assertEqual(self.mock.call_args.args[3]["instructions"], miyo.RECAP)
        for secret in [self.session, self.anilist, "Pluto", "Anime suggestions?"]:
            self.assertNotIn(secret.encode(), self.db.read_bytes())

    def test_no_model_tools_instructions_or_arbitrary_roles(self):
        for field in ("model", "instructions", "uid", "tools", "max_output_tokens", "url"):
            self.deny(400, {**chat(), field: "invalid"})
        for role in ("system", "developer", "assistant"):
            self.deny(400, {**chat(), "messages": [{"role": role, "content": "hi"}]})
        self.deny(413, {**chat(), "messages": [{"role": "user", "content": "字" * 600}]})
        self.deny(400, {"id": secrets.token_hex(16), "title": "Pluto", "progress": -1,
                        "unit": "episode"}, "/v1/recap")
        self.mock.assert_not_called()

    def test_per_user_limits_across_new_sessions(self):
        for _ in range(3):
            self.call(chat())
        self.deny(429, chat(), token=self.login())
        with self.conn:
            self.conn.execute("UPDATE calls SET ts=ts-70")
        with patch("miyo.start_times", return_value=(0, 0)):
            for _ in range(7):
                self.conn.execute("UPDATE calls SET ts=ts-70")
                self.conn.commit()
                self.call(chat())
            self.conn.execute("UPDATE calls SET ts=ts-70")
            self.conn.commit()
            self.deny(429, chat())

    def test_provider_failure_retains_reservation(self):
        self.mock.side_effect = TimeoutError()
        with self.assertRaises(TimeoutError):
            self.call(chat())
        self.assertEqual(self.conn.execute("SELECT sum(cost) FROM calls").fetchone()[0], miyo.RESERVE)

    def test_daily_and_monthly_concurrency(self):
        for cap in ("MONTH", "DAY"):
            with self.conn:
                self.conn.execute("DELETE FROM calls")
            def competing_call(_):
                try:
                    self.call(chat())
                    return 200
                except miyo.Denied as exc:
                    return exc.status
            with patch.object(miyo, cap, miyo.RESERVE), futures.ThreadPoolExecutor(6) as workers:
                self.assertEqual(sorted(workers.map(competing_call, range(6))), [200] + [429] * 5)

    @patch("miyo.send_feedback")
    def test_feedback_is_separate_and_protected(self, send):
        def submit(data, token=None):
            return self.call(data, "/v1/feedback", token=token, key=None, webhook="fixture")
        data = dict(id=secrets.token_hex(16), category="BUG", message="Test @everyone", version="1.5.4")
        self.deny(401, data, "/v1/feedback", "invalid", None, "fixture")
        self.deny(400, {**data, "url": "invalid"}, "/v1/feedback", self.session, None, "fixture")
        self.assertEqual(submit(data), {"sent": True})
        self.deny(409, data, "/v1/feedback", self.session, None, "fixture")
        self.deny(429, {**data, "id": secrets.token_hex(16)}, "/v1/feedback", self.session, None, "fixture")
        self.deny(503, chat(), key=None, webhook="fixture")
        send.assert_called_once()
        self.assertEqual(send.call_args.args[1]["allowed_mentions"], {"parse": []})
        self.assertNotIn(self.anilist, str(send.call_args))
        self.mock.assert_not_called()
        self.assertEqual(miyo.totals(self.conn, int(time.time())), (0, 0))

    def test_utc_rollover(self):
        utc = miyo.dt.timezone.utc
        for month, expected in ((1, (0, miyo.RESERVE)), (2, (0, 0))):
            now = int(miyo.dt.datetime(2026, month, 2 if month == 1 else 1, tzinfo=utc).timestamp())
            with self.conn:
                self.conn.execute("DELETE FROM calls")
                self.conn.execute("INSERT INTO calls VALUES (1,'a',?,?)", (now-1, miyo.RESERVE))
            self.assertEqual(miyo.totals(self.conn, now), expected)


if __name__ == "__main__":
    unittest.main()

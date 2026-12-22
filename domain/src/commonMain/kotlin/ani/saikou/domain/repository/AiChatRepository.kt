package ani.saikou.domain.repository

import ani.saikou.domain.source.AiChatService

/** Miyo AI uses only explicit user input. Reading and viewing lists stay on the device. */
interface AiChatRepository : AiChatService

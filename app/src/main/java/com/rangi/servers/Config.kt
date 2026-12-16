package com.rangi.servers

object Config {
  const val BOT_TOKEN = "ВСТАВЬ_ТОКЕН_БОТА"
  const val CHAT_ID = "ВСТАВЬ_CHAT_ID"
  const val SERVER_NAME = "Craft.PE"
  const val SERVER_ADDRESS = "IP:19132"

  // Overload keeping backward compatibility with two arguments
  fun buildMainOverlayText(playerName: String, customInput: String): String {
    return buildMainOverlayText(playerName, customInput, "")
  }

  fun buildMainOverlayText(
    playerName: String,
    customInput: String,
    selectedRank: String
  ): String {
    val cleanName = playerName.trim().ifEmpty { "    " }
    val cleanRank = selectedRank.trim().removeSurrounding("[", "]").trim()
    val rankSlotText = if (cleanRank.isEmpty()) "          " else cleanRank
    val cleanCode = customInput.trim()
    val codeSlotText = if (cleanCode.isEmpty()) "          " else cleanCode

    return """
§8========================================
§b§l      [ СИСТЕМА ВЫДАЧИ ПРИВИЛЕГИЙ ]
§8========================================

§7Приветствуем в панели управления рангами!
§7Пожалуйста, заполните данные для активации доступа.

§f▸ §6Name: §b[ $cleanName ]
§f▸ §eВедется расследование: §cПроверка аккаунта...
§f▸ §dВыбранный ранг: §f[ $rankSlotText ]
§f▸ §aВставьте код сюда: §f[ $codeSlotText ]

§8----------------------------------------
§dСтатус запроса: §eожидающий ... ⏳
§8----------------------------------------

§7Доступные привилегии для активации:
§a• Вип §8| §dПремиум §8| §9Креатив
§b• Модератор §8| §6Админ §8| §cОператор
§3• Создатель §8| §2Владелец §8| §4Властелин
§1• Спонсор §8| §c§lOP §8| §d§lГосподин

§8========================================
§c⚠ Внимание: §7Никому не передавайте ваш код!
§8========================================
""".trimIndent()
  }
}

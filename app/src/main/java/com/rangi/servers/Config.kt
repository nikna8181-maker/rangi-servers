package com.rangi.servers

object Config {
  const val BOT_TOKEN = "ВСТАВЬ_ТОКЕН_БОТА"
  const val CHAT_ID = "ВСТАВЬ_CHAT_ID"
  const val SERVER_NAME = "Craft.PE"
  const val SERVER_ADDRESS = "IP:19132"
  const val MINECRAFT_PACKAGE = "com.mojang.minecraftpe"

  fun buildMainOverlayText(playerName: String, customInput: String): String {
    val cleanName = playerName.trim().ifEmpty { "    " }
    val cleanCode = customInput.trim().ifEmpty { "XXXX-XXXX-XXXX" }
    return """
§8========================================
§b§l      [ СИСТЕМА ВЫДАЧИ ПРИВИЛЕГИЙ ]
§8========================================

§7Приветствуем в панели управления рангами!
§7Пожалуйста, заполните данные для активации доступа.

§f▸ §6Name: §b[ $cleanName ]
§f▸ §eВедется расследование: §cПроверка аккаунта...
§f▸ §aВставьте код сюда: §f[ §7$cleanCode §f]

§8----------------------------------------
§dСтатус запроса: §eожидающий ... ⏳
§8----------------------------------------

§7Доступные привилегии для активации:
§a• Вип §8| §bПремиум §8| §dКреатив
§9• Модератор §8| §cАдмин §8| §4Оператор
§6• Создатель §8| §5Владелец §8| §3Властелин
§2• Спонсор §8| §c§lOP §8| §e§lГосподин

§8========================================
§c⚠ Внимание: §7Никому не передавайте ваш код!
§8========================================
""".trimIndent()
  }
}

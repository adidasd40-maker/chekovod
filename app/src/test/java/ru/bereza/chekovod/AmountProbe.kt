object AmountProbe {
    @JvmStatic
    fun main(args: Array<String>) {
        val samples = listOf(
            "*6502 Покупка 336,05р PSB-RETAIL 0088889 Доступно 9374,78р",
            "Покупка 336,05₽ PSB-RETAIL 0088889 Доступно 9374,78₽",
            "Покупка на 89,90 ₽ в ПЯТЁРОЧКА. Карта *6502",
            "Магнит 1 234,56 ₽. Покупка. Доступно 8 000 ₽",
            "Перевод 5 000 ₽ от Иванов И. И. Доступно 12 000 ₽"
        )
        samples.forEach { line ->
            println("IN : $line")
            println("OUT: ${ru.bereza.chekovod.notify.AmountParser.fromLine(line)}")
        }
    }
}

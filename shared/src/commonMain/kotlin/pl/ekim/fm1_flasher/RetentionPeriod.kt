package pl.ekim.fm1_flasher

enum class RetentionPeriod(val id: String, val hours: Int?, val label: AppText) {
    ONE_HOUR("1h", 1, msg("retention_one_hour")),
    ONE_DAY("1", 24, msg("retention_one_day")),
    SEVEN_DAYS("7", 7 * 24, msg("retention_days", 7)),
    FOURTEEN_DAYS("14", 14 * 24, msg("retention_days", 14)),
    THIRTY_DAYS("30", 30 * 24, msg("retention_days", 30)),
    NINETY_DAYS("90", 90 * 24, msg("retention_days", 90)),
    UNLIMITED("unlimited", null, msg("history_unlimited"));

    val millis: Long? get() = hours?.times(3_600_000L)
}

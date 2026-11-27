package com.project.autoledger

/** 알림 문구에서 개인정보로 보이는 부분을 가립니다. (규칙 기반이라 100% 완벽하지는 않음) */
object Mask {
    private val BALANCE = Regex("""(잔액|잔고|한도|누적금액|누적)\s*:?\s*[\d,]+\s*원""")
    private val CARD = Regex("""\d{4}[-\s]?[\d*]{2,4}[-\s]?[\d*]{2,4}[-\s]?\d{2,4}""")
    private val ACCOUNT = Regex("""\d{2,6}-\d{2,6}-\d{3,8}(-\d{1,4})?""")
    private val LONG_DIGITS = Regex("""\d{9,}""")
    private val PAREN4 = Regex("""\(\d{4}\)""")
    private val NAME = Regex("""[가-힣]{2,4}(?=님)""")

    fun apply(s: String?): String? = s
        ?.replace(BALANCE) { "${it.groupValues[1]} ***원" }
        ?.replace(CARD, "****-****-****-****")
        ?.replace(ACCOUNT, "***-***-***")
        ?.replace(LONG_DIGITS, "***")
        ?.replace(PAREN4, "(****)")
        ?.replace(NAME) { "○".repeat(it.value.length) }
}
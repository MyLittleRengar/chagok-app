package com.project.autoledger

data class Parsed(val amount: Long, val merchant: String, val type: String)

object Parser {
    private val AMOUNT = Regex("""([0-9][0-9,]*)\s*원""")
    private val TIME = Regex("""\d{1,2}[:/]\d{2}""")
    private val SKIP_BEFORE = listOf("잔액", "누적", "한도", "잔고")
    private val BAD_WORDS = listOf(
        "승인", "결제", "출금", "입금", "사용", "잔액", "누적", "한도",
        "카드", "체크", "님", "일시불", "할부"
    )
    // 제목이 이런 단어를 포함하면 가맹점이 아니라 앱 이름으로 봄
    private val APP_NAMES = listOf(
        "KB", "Pay", "페이", "신한", "SOL", "카카오", "토스", "toss",
        "NH", "농협", "iM", "뱅크", "네이버"
    )

    fun parse(title: String?, text: String?): Parsed? {
        val full = listOfNotNull(title, text).joinToString("\n")
        if (full.isBlank() || full.contains("취소")) return null

        val type = when {
            full.contains("입금") -> "income"
            listOf("승인", "결제", "출금", "사용").any { full.contains(it) } -> "expense"
            else -> return null
        }

        // 잔액·누적금액 앞의 숫자는 건너뛰고 첫 번째 결제 금액을 선택
        val amount = AMOUNT.findAll(full).firstNotNullOfOrNull { m ->
            val before = full.substring(maxOf(0, m.range.first - 6), m.range.first)
            if (SKIP_BEFORE.any { before.contains(it) }) null
            else m.groupValues[1].replace(",", "").toLongOrNull()
        } ?: return null

        // 가맹점: 본문 우선 → 없으면 제목(앱 이름 같으면 제외) → 그래도 없으면 확인 필요
        val merchant = pickMerchant(text)
            ?: pickMerchant(title)?.takeUnless { t ->
                APP_NAMES.any { t.contains(it, ignoreCase = true) }
            }
            ?: "확인 필요"

        return Parsed(amount, merchant.take(40), type)
    }

    private fun pickMerchant(s: String?): String? =
        s?.lines()
            ?.map { it.replace(AMOUNT, "").trim() }
            ?.firstOrNull { line ->
                line.isNotEmpty() && !line.startsWith("[") &&
                        !TIME.containsMatchIn(line) && BAD_WORDS.none { line.contains(it) }
            }
}
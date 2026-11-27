package com.project.autoledger

import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    @Test fun 여러줄_승인() {
        val p = Parser.parse("KB Pay", "승인\n스타벅스 4,500원\n일시불")!!
        assertEquals(4500L, p.amount)
        assertEquals("스타벅스", p.merchant)
        assertEquals("expense", p.type)
    }

    @Test fun 잔액_숫자는_건너뜀() {
        val p = Parser.parse("출금", "편의점\n출금 5,000원\n잔액 1,234,567원")!!
        assertEquals(5000L, p.amount)
    }

    @Test fun 취소는_무시() {
        assertNull(Parser.parse("신한카드", "승인취소 12,000원"))
    }

    @Test fun 입금() {
        val p = Parser.parse("카카오뱅크", "입금 30,000원")!!
        assertEquals("income", p.type)
        assertEquals(30000L, p.amount)
    }
}
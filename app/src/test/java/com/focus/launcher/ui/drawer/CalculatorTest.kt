package com.focus.launcher.ui.drawer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sums typed into the app search (issue 60): "12*3" shows "12 × 3 = 36". */
class CalculatorTest {
    private fun answer(query: String) = calculate(query)?.result

    @Test fun `a sum is shown tidied, with its answer`() {
        assertEquals(Calculation("12 × 3", "36"), calculate("12*3"))
        assertEquals(Calculation("12 × 3", "36"), calculate(" 12 × 3 "))
        assertEquals(Calculation("(2 + 3) × 4", "20"), calculate("(2+3)*4"))
        assertEquals(Calculation("3 × -4", "-12"), calculate("3*-4"))
        assertEquals(Calculation("7 ÷ 2", "3.5"), calculate("7/2"))
        assertEquals(Calculation("80 - 25%", "60"), calculate("80-25%"))
    }

    @Test fun `precedence and brackets`() {
        assertEquals("14", answer("2+3*4"))
        assertEquals("20", answer("(2+3)*4"))
        assertEquals("2", answer("8/2/2"))
        assertEquals("1", answer("5-3-1"))
        assertEquals("21", answer("((1+2)*(3+4))"))
    }

    @Test fun `signs, decimals and the other ways to write operators`() {
        assertEquals("-3", answer("-5+2"))
        assertEquals("5", answer("3--2"))
        assertEquals("-6", answer("-(1+2)*2"))
        assertEquals("0.75", answer(".5+.25"))
        assertEquals("0.5", answer("2÷4"))
        assertEquals("-1", answer("1−2"))
        assertEquals("2", answer("1+1="))
    }

    @Test fun `decimals come out as people expect`() {
        assertEquals("0.3", answer("0.1+0.2"))
        assertEquals("0.333333333333333", answer("1/3"))
        assertEquals("0.666666666666667", answer("2/3"))
        assertEquals("1", answer("1/3*3"))
        assertEquals("100", answer("50*2"))
        assertEquals("0", answer("2-2"))
    }

    @Test fun `percent`() {
        assertEquals("12", answer("15%*80"))
        assertEquals("12", answer("80*15%"))
        assertEquals("220", answer("200+10%"))
        assertEquals("60", answer("80-25%"))
        assertEquals("0.5", answer("50%*1"))
    }

    @Test fun `big and small numbers`() {
        assertEquals("123456789000", answer("123456789*1000"))
        assertEquals("1E+15", answer("1000000*1000000000"))
        assertEquals("9.9999998E+15", answer("99999999*99999999"))
        assertEquals("1E-12", answer("1/1000000000000"))
        assertEquals("0.000001", answer("1/1000000"))
    }

    @Test fun `division by zero gives no answer`() {
        assertNull(calculate("1/0"))
        assertNull(calculate("5/(2-2)"))
        assertNull(calculate("0/0"))
    }

    @Test fun `not a sum`() {
        assertNull(calculate(""))
        assertNull(calculate("12"))         // one number
        assertNull(calculate("-12"))        // a sign is no operator
        assertNull(calculate("(12)"))
        assertNull(calculate("50%"))
        assertNull(calculate("12+"))        // still typing
        assertNull(calculate("+"))
        assertNull(calculate("5 5"))        // two numbers, no operator
        assertNull(calculate("2(3)"))       // no implied multiplication
        assertNull(calculate("5 % 3"))      // no remainder: % is a percentage
        assertNull(calculate("1.2.3+4"))    // a version number
        assertNull(calculate("(1+2"))
        assertNull(calculate("1+2)"))
        assertNull(calculate("maps"))
        assertNull(calculate("2048"))
        assertNull(calculate("1+1 x"))
        assertNull(calculate("١+١"))        // other digits are not read
        assertNull(calculate("1" + "+1".repeat(150))) // longer than anyone types
    }
}

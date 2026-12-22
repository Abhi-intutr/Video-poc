package com.example.poshvideo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.example.poshvideo.service.NumberExtractor;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NumberExtractorTest {

    @Test
    void digitsWithCurrencyAndCommas() {
        assertEquals(Set.of("50000"), NumberExtractor.extract("a fine of up to ₹50,000"));
    }

    @Test
    void wordsAndDigitsCompareEqual() {
        assertEquals(NumberExtractor.extract("₹50,000"), NumberExtractor.extract("fifty thousand rupees"));
        assertEquals(NumberExtractor.extract("10"), NumberExtractor.extract("ten"));
    }

    @Test
    void lakhAndCrore() {
        assertEquals(Set.of("100000"), NumberExtractor.extract("one lakh rupees"));
        assertEquals(Set.of("20000000"), NumberExtractor.extract("two crore"));
    }

    @Test
    void hyphenatedAndCompoundNumbers() {
        assertEquals(Set.of("25"), NumberExtractor.extract("twenty-five staff"));
        assertEquals(Set.of("105"), NumberExtractor.extract("one hundred and five people"));
    }

    @Test
    void loneOneIsAPronounNotANumber() {
        assertEquals(Set.of(), NumberExtractor.extract("Short sentences, one idea each."));
    }

    @Test
    void separateNumbersStaySeparate() {
        assertEquals(Set.of("10", "20"), NumberExtractor.extract("ten and twenty people"));
        assertEquals(Set.of("7", "2026"), NumberExtractor.extract("7 May 2026"));
    }

    @Test
    void decimals() {
        assertEquals(Set.of("3.5"), NumberExtractor.extract("3.50"));
    }
}

package com.codelens.qa;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.retrieval.RetrievedChunk;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CitationValidatorTest {

    private static RetrievedChunk chunk(String path, int s, int e) {
        return new RetrievedChunk(UUID.randomUUID(), path, s, e, null, "code", 0.9);
    }

    private final List<RetrievedChunk> sources = List.of(chunk("a/A.java", 1, 10), chunk("b/B.java", 5, 20), chunk("c/C.java", 1, 3));

    @Test
    void buildsCitationsFromStoredChunkDataNotModelText() {
        var v = CitationValidator.validate("In A [1] and B [2][3].", sources);
        assertThat(v.citations()).hasSize(3);
        assertThat(v.grounded()).isTrue();
        assertThat(v.citations().get(1).path()).isEqualTo("b/B.java");
        assertThat(v.citations().get(1).startLine()).isEqualTo(5);
        assertThat(v.citations().get(1).endLine()).isEqualTo(20);
    }

    @Test
    void stripsInvalidNumbersAndCountsThem() {
        var v = CitationValidator.validate("See [1] and [9] and [0].", sources);
        assertThat(v.text()).isEqualTo("See [1] and  and .");
        assertThat(v.dropped()).isEqualTo(2);
        assertThat(v.citations()).hasSize(1);
    }

    @Test
    void expandsCommaListsAndKeepsFirstAppearanceOrder() {
        assertThat(CitationValidator.validate("Both [1, 3] apply.", sources).text()).isEqualTo("Both [1][3] apply.");
        var v = CitationValidator.validate("Order: [3] then [1] then [3].", sources);
        assertThat(v.citations()).extracting(Citation::index).containsExactly(3, 1);
    }

    @Test
    void ignoresMarkersInCodeAndGluedToWords() {
        var v = CitationValidator.validate("Run `args[1]` then:\n```java\nint x = arr[2];\n```\nand it is in [2].", sources);
        assertThat(v.citations()).extracting(Citation::index).containsExactly(2);
        assertThat(v.text()).contains("args[1]").contains("arr[2]");
        assertThat(v.dropped()).isZero();
        var glued = CitationValidator.validate("The items[2] list and a[1] value.", sources);
        assertThat(glued.citations()).isEmpty();
        assertThat(glued.text()).contains("items[2]");
    }

    @Test
    void answersWithoutValidCitationsAreNotGroundedAndRefusalsAreRecognised() {
        assertThat(CitationValidator.validate("Claim with no sources.", sources).grounded()).isFalse();
        var refusal = CitationValidator.validate("I couldn’t find this in the indexed code. Maybe [1].", sources);
        assertThat(refusal.grounded()).isFalse();
        assertThat(refusal.citations()).isEmpty();
        assertThat(CitationValidator.validate(null, sources).text()).isEmpty();
    }

    @Test
    void handlesHugeNumbersAndRegexSpecialCharacters() {
        var v = CitationValidator.validate("Huge [99999999999] number [2].", sources);
        assertThat(v.dropped()).isEqualTo(1);
        assertThat(v.citations()).hasSize(1);
        assertThat(CitationValidator.validate("a $1 [1] \\ back", sources).text()).isEqualTo("a $1 [1] \\ back");
    }
}

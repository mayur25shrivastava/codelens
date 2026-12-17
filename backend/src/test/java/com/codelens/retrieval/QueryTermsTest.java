package com.codelens.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class QueryTermsTest {

    @Test
    void identifiersComeFirstAndAreAlsoSplitIntoParts() {
        List<String> t = QueryTerms.extract("How does OwnerController.addPet handle the max_chars limit?");
        assertThat(t).contains("ownercontroller", "addpet", "max", "chars", "limit", "pet", "add", "owner");
        assertThat(t.indexOf("addpet")).isLessThan(t.indexOf("limit"));
        assertThat(t).doesNotContain("how", "the", "does");
    }

    @Test
    void queryStringIsAlwaysSafeForToTsquery() {
        assertThat(QueryTerms.toTsQuery("what's 'x'; drop table --")).matches("[a-z0-9 |]+");
        assertThat(QueryTerms.toTsQuery("   ")).isNull();
        assertThat(QueryTerms.toTsQuery("the of a")).isNull();
        assertThat(QueryTerms.toTsQuery(null)).isNull();
    }

    @Test
    void capsTheNumberOfTermsAndKeepsWholeIdentifiers() {
        assertThat(QueryTerms.extract("aa bb cc dd ee ff gg hh ii jj kk ll mm nn oo pp")).hasSize(QueryTerms.MAX_TERMS);
        assertThat(QueryTerms.extract("parseJSONResponse")).contains("parsejsonresponse");
        assertThat(QueryTerms.extract("find .gitignore handling")).contains("gitignore");
    }
}

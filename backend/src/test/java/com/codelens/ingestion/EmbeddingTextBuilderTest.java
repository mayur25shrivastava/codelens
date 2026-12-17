package com.codelens.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.codelens.chunking.CodeChunk;
import org.junit.jupiter.api.Test;

class EmbeddingTextBuilderTest {

    @Test
    void includesSymbolAndSignatureBeforeTheCode() {
        String text = EmbeddingTextBuilder.build("Owner.java", "java",
                new CodeChunk(21, 28, "void addPet() {}", "Owner.addPet", "method", "public void addPet(Pet pet)"));
        assertThat(text).contains("File: Owner.java", "Language: java", "Symbol: Owner.addPet (method)",
                "Signature: public void addPet(Pet pet)");
        assertThat(text.indexOf("Signature:")).isLessThan(text.indexOf("---"));
        assertThat(text).endsWith("void addPet() {}");
    }

    @Test
    void lineChunksHaveNoSymbolOrSignature() {
        String text = EmbeddingTextBuilder.build("a.py", "python", new CodeChunk(1, 1, "x", null, "window"));
        assertThat(text).doesNotContain("Symbol:").doesNotContain("Signature:");
    }

    @Test
    void headerOffEmbedsTheBareCode() {
        String text = EmbeddingTextBuilder.build("Owner.java", "java",
                new CodeChunk(21, 28, "void addPet() {}", "Owner.addPet", "method", "public void addPet(Pet pet)"), false);
        assertThat(text).isEqualTo("void addPet() {}");
    }

    @Test
    void headerOnIsTheDefault() {
        CodeChunk c = new CodeChunk(1, 1, "x", null, "window");
        assertThat(EmbeddingTextBuilder.build("a.py", "python", c)).isEqualTo(EmbeddingTextBuilder.build("a.py", "python", c, true));
    }
}

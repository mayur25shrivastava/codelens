package com.codelens.chunking;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class JavaAstChunkerTest {

    private final LineChunker line = new LineChunker(60, 10, 2000);
    private final JavaAstChunker ast = new JavaAstChunker(line, 2000, 5);

    private static final String SAMPLE = String.join("\n",
            "package org.example.owner;",
            "",
            "import java.util.List;",
            "import java.util.Map;",
            "",
            "/**",
            " * An owner.",
            " */",
            "@Entity",
            "public class Owner extends Person {",
            "    private String name;",
            "    private final List<Pet> pets = new ArrayList<>();",
            "",
            "    public Owner(String name) {",
            "        this.name = name;",
            "    }",
            "",
            "    public String getName() { return name; }",
            "    public void setName(String n) { this.name = n; }",
            "",
            "    /** Adds a pet. */",
            "    public void addPet(Pet pet) {",
            "        if (pet == null) {",
            "            throw new IllegalArgumentException(\"pet\");",
            "        }",
            "        pets.add(pet);",
            "        pet.setOwner(this);",
            "    }",
            "",
            "    private int counter;",
            "",
            "    public static class Builder {",
            "        public Owner build() {",
            "            Owner o = new Owner(\"x\");",
            "            o.counter = 1;",
            "            return o;",
            "        }",
            "    }",
            "",
            "    enum Kind { A, B }",
            "}",
            "");

    private List<CodeChunk> sample() {
        return ast.chunk("Owner.java", "java", SAMPLE);
    }

    private CodeChunk bySymbol(List<CodeChunk> chunks, String symbol) {
        return chunks.stream().filter(c -> symbol.equals(c.symbolName())).findFirst().orElseThrow();
    }

    @Test
    void importsHeaderMethodsFieldsAndNestedTypesGetTheirOwnChunks() {
        List<CodeChunk> cs = sample();
        assertThat(cs.get(0).symbolType()).isEqualTo("imports");
        assertThat(cs.get(0).startLine()).isEqualTo(1);
        assertThat(cs.get(0).endLine()).isEqualTo(4);
        assertThat(cs.get(0).symbolName()).isEqualTo("org.example.owner");

        CodeChunk header = bySymbol(cs, "Owner");
        assertThat(header.symbolType()).isEqualTo("class");
        assertThat(header.startLine()).isEqualTo(6);
        assertThat(header.endLine()).isEqualTo(12);
        assertThat(header.content()).contains("@Entity", "An owner.", "pets = new").doesNotContain("getName");
        assertThat(header.signature()).contains("getName", "addPet");

        CodeChunk add = bySymbol(cs, "Owner.addPet");
        assertThat(add.startLine()).isEqualTo(21);
        assertThat(add.endLine()).isEqualTo(28);
        assertThat(add.content()).startsWith("    /** Adds a pet. */");
        assertThat(add.symbolType()).isEqualTo("method");
        assertThat(add.signature()).isEqualTo("public void addPet(Pet pet)");

        assertThat(cs).anyMatch(c -> c.symbolType().equals("fields") && c.startLine() == 30);
        assertThat(bySymbol(cs, "Owner.Builder").symbolType()).isEqualTo("class");
        assertThat(bySymbol(cs, "Owner.Builder.build").symbolType()).isEqualTo("method");
        assertThat(bySymbol(cs, "Owner.Kind").symbolType()).isEqualTo("enum");
    }

    @Test
    void tinyAdjacentMethodsAreMergedAndAllNamesAreInTheSymbol() {
        CodeChunk merged = sample().stream().filter(c -> c.symbolType().equals("methods")).findFirst().orElseThrow();
        assertThat(merged.startLine()).isEqualTo(14);
        assertThat(merged.endLine()).isEqualTo(19);
        assertThat(merged.symbolName()).isEqualTo("Owner.Owner, Owner.getName, Owner.setName");
    }

    @Test
    void contentIsExactlyTheCitedLinesAndChunksDoNotOverlap() {
        List<CodeChunk> cs = sample();
        String[] src = SAMPLE.split("\n");
        for (int i = 0; i < cs.size(); i++) {
            CodeChunk c = cs.get(i);
            assertThat(c.content()).isEqualTo(String.join("\n", Arrays.copyOfRange(src, c.startLine() - 1, c.endLine())));
            if (i > 0) {
                assertThat(c.startLine()).isGreaterThan(cs.get(i - 1).endLine());
            }
        }
    }

    @Test
    void crlfSourceGivesTheSameChunks() {
        List<CodeChunk> crlf = ast.chunk("Owner.java", "java", SAMPLE.replace("\n", "\r\n"));
        assertThat(crlf).hasSameSizeAs(sample());
        assertThat(crlf).noneMatch(c -> c.content().contains("\r"));
    }

    @Test
    void oversizedMethodIsSplitOnWholeStatementsAndKeepsItsSignature() {
        StringBuilder big = new StringBuilder("public class Big {\n    public void run() {\n");
        for (int i = 0; i < 40; i++) {
            big.append("        doSomething").append(i).append("(argumentNumberOne, argumentNumberTwo);\n");
        }
        big.append("    }\n}\n");
        List<CodeChunk> pieces = new JavaAstChunker(line, 500, 5).chunk("Big.java", "java", big.toString()).stream()
                .filter(c -> "Big.run".equals(c.symbolName())).toList();
        assertThat(pieces.size()).isGreaterThan(3);
        for (int i = 0; i < pieces.size(); i++) {
            assertThat(pieces.get(i).content().length()).isLessThanOrEqualTo(500);
            assertThat(pieces.get(i).signature()).isEqualTo("public void run()");
            if (i > 0) {
                assertThat(pieces.get(i).startLine()).isEqualTo(pieces.get(i - 1).endLine() + 1);
            }
        }
        assertThat(pieces.get(1).content().lines()).allMatch(l -> l.isBlank() || l.contains("doSomething") || l.trim().equals("}"));
    }

    @Test
    void aSingleHugeLineIsCappedRatherThanDropped() {
        String src = "public class L {\n    String s = \"" + "x".repeat(1200) + "\";\n}\n";
        List<CodeChunk> cs = new JavaAstChunker(line, 500, 5).chunk("L.java", "java", src);
        assertThat(cs).isNotEmpty();
        assertThat(cs).allMatch(c -> c.content().length() <= 500);
    }

    @Test
    void interfacesAnnotationsAnonymousClassesAndInitialisers() {
        String misc = String.join("\n",
                "public interface Repo<T extends Comparable<T>> {",
                "    T find(long id) throws java.io.IOException;",
                "    default int count() { return 0; }",
                "}",
                "@interface Marker { String value() default \"\"; }",
                "abstract class Base {",
                "    static { System.out.println(\"init\"); }",
                "    abstract void go();",
                "    void anon() {",
                "        Runnable r = new Runnable() { public void run() { go(); } };",
                "        r.run();",
                "        r.run();",
                "        r.run();",
                "    }",
                "}",
                "");
        List<CodeChunk> cs = ast.chunk("Misc.java", "java", misc);
        assertThat(bySymbol(cs, "Repo").symbolType()).isEqualTo("interface");
        assertThat(bySymbol(cs, "Marker").symbolType()).isEqualTo("annotation");
        assertThat(bySymbol(cs, "Base.anon").content()).contains("new Runnable");
        assertThat(cs).anyMatch(c -> c.signature() != null && c.signature().contains("find(long id)"));
    }

    @Test
    void unparseableOrTypelessFilesFallBackToTheLineChunker() {
        assertThat(ast.chunk("Bad.java", "java", "public class { this is not java ((( \n int x = ;\n"))
                .isNotEmpty().allMatch(c -> c.symbolType().equals("window"));
        assertThat(ast.chunk("package-info.java", "java", "/** Docs. */\npackage org.example;\n"))
                .isNotEmpty().allMatch(c -> c.symbolType().equals("window"));
        assertThat(ast.chunk("E.java", "java", "  \n")).isEmpty();
        assertThat(ast.chunk("E.java", "java", null)).isEmpty();
    }

    @Test
    void pathologicallyNestedSourceDoesNotCrashTheChunker() {
        String deep = "class D { int x = " + "(".repeat(4000) + "1" + ")".repeat(4000) + "; }";
        assertThat(ast.chunk("D.java", "java", deep)).isNotEmpty();
    }

    @Test
    void routingUsesAstForJavaAndLinesForOtherLanguagesAndVersionsBoth() {
        RoutingChunker router = new RoutingChunker(ast, line);
        assertThat(router.version()).isEqualTo("java-ast-v1+line-v1");
        assertThat(router.chunk("a.py", "python", "def f():\n    return 1\n").get(0).symbolType()).isEqualTo("window");
        assertThat(router.chunk("Owner.java", "java", SAMPLE)).hasSameSizeAs(sample());
    }
}

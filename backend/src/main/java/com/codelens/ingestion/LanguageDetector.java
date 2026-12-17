package com.codelens.ingestion;

import java.util.Locale;
import java.util.Map;

/** Maps a file path to a language label by extension / well-known file name. */
public final class LanguageDetector {

    private static final Map<String, String> BY_EXTENSION = Map.ofEntries(
            Map.entry("java", "java"), Map.entry("kt", "kotlin"), Map.entry("kts", "kotlin"),
            Map.entry("js", "javascript"), Map.entry("jsx", "javascript"), Map.entry("mjs", "javascript"),
            Map.entry("cjs", "javascript"), Map.entry("ts", "typescript"), Map.entry("tsx", "typescript"),
            Map.entry("py", "python"), Map.entry("go", "go"), Map.entry("rs", "rust"), Map.entry("rb", "ruby"),
            Map.entry("php", "php"), Map.entry("cs", "csharp"), Map.entry("c", "c"), Map.entry("h", "c"),
            Map.entry("cpp", "cpp"), Map.entry("cc", "cpp"), Map.entry("hpp", "cpp"), Map.entry("swift", "swift"),
            Map.entry("scala", "scala"), Map.entry("sql", "sql"), Map.entry("sh", "shell"), Map.entry("bash", "shell"),
            Map.entry("md", "markdown"), Map.entry("markdown", "markdown"), Map.entry("json", "json"),
            Map.entry("yml", "yaml"), Map.entry("yaml", "yaml"), Map.entry("xml", "xml"), Map.entry("html", "html"),
            Map.entry("css", "css"), Map.entry("scss", "scss"), Map.entry("properties", "properties"),
            Map.entry("toml", "toml"), Map.entry("gradle", "groovy"), Map.entry("groovy", "groovy"));

    private static final Map<String, String> BY_NAME = Map.of(
            "dockerfile", "dockerfile", "makefile", "makefile");

    private LanguageDetector() {}

    public static String detect(String relativePath) {
        String name = FileFilter.fileName(relativePath).toLowerCase(Locale.ROOT);
        String byName = BY_NAME.get(name);
        if (byName != null) {
            return byName;
        }
        return BY_EXTENSION.getOrDefault(FileFilter.extension(name), "text");
    }
}

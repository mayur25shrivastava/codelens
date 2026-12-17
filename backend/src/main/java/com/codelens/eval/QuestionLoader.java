package com.codelens.eval;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Reads a question file. SafeConstructor: the file can only produce plain lists, maps and scalars. */
public final class QuestionLoader {

    private QuestionLoader() {}

    public static List<Question> load(Path file) throws IOException {
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return QuestionParser.parse(new Yaml(new SafeConstructor(new LoaderOptions())).load(r));
        }
    }
}

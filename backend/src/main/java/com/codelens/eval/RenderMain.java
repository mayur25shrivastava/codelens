package com.codelens.eval;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Offline entry point: {@code RenderMain results.json report.md}. Needs no database, network or Spring. */
public final class RenderMain {

    private RenderMain() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("usage: RenderMain <results.json> <report.md>");
            System.exit(2);
        }
        RunResult r = ResultsIO.read(Path.of(args[0]));
        Files.writeString(Path.of(args[1]), ReportRenderer.render(r), StandardCharsets.UTF_8);
        System.out.println("wrote " + args[1]);
    }
}

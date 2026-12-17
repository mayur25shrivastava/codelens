package com.codelens.ingestion;

import com.codelens.chunking.Chunker;
import com.codelens.chunking.JavaAstChunker;
import com.codelens.chunking.RoutingChunker;
import com.codelens.chunking.LineChunker;
import com.codelens.common.config.CodeLensProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class IngestionConfig {

    @Bean
    IngestionLimits ingestionLimits(CodeLensProperties props) {
        CodeLensProperties.Ingestion i = props.ingestion();
        return new IngestionLimits(i.maxFiles(), i.maxFileBytes(), i.maxIndexedBytes());
    }

    @Bean
    FileFilter fileFilter(IngestionLimits limits) {
        return new FileFilter(limits);
    }

    @Bean
    RepoScanner repoScanner(FileFilter filter, IngestionLimits limits) {
        return new RepoScanner(filter, limits);
    }

    /** Java gets the AST chunker (switchable off for the Phase 9 comparison); everything else the line chunker. */
    @Bean
    Chunker chunker(CodeLensProperties props) {
        CodeLensProperties.Chunking c = props.chunking();
        LineChunker line = new LineChunker(c.windowLines(), c.overlapLines(), c.maxChars());
        if (!c.javaAst()) {
            return line;
        }
        return new RoutingChunker(new JavaAstChunker(line, c.maxChars(), c.smallMethodLines()), line);
    }
}

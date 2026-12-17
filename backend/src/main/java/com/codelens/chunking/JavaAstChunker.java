package com.codelens.chunking;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.Range;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.AnnotationDeclaration;
import com.github.javaparser.ast.body.BodyDeclaration;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.stmt.BlockStmt;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/**
 * Structure-aware chunker for Java (docs/RAG_DESIGN.md section 2).
 *
 * <p>Per type: a header chunk (Javadoc, annotations, declaration, fields and constants before the first method),
 * one chunk per method/constructor (with its leading comment), and chunks for fields declared after methods.
 * Nested types are handled recursively with symbols like {@code Outer.Inner.method}. A package/imports chunk comes
 * first. Runs of tiny adjacent methods (getters/setters) are merged. Anything larger than {@code maxChars} is split
 * at statement boundaries, then blank lines, then plain lines. Chunk text is always real, contiguous source.
 *
 * <p>Falls back to the supplied line chunker when the file does not parse or declares no type. The source is
 * untrusted: it is only parsed, never executed, and any parser failure (including stack exhaustion) falls back.
 */
public final class JavaAstChunker implements Chunker {

    public static final String VERSION = "java-ast-v1";
    private static final int MAX_SIGNATURE_CHARS = 400;

    private final Chunker fallback;
    private final int maxChars;
    private final int smallMethodLines;

    public JavaAstChunker(Chunker fallback, int maxChars, int smallMethodLines) {
        if (maxChars < 1) {
            throw new IllegalArgumentException("maxChars must be >= 1");
        }
        this.fallback = fallback;
        this.maxChars = maxChars;
        this.smallMethodLines = smallMethodLines;
    }

    @Override
    public String version() {
        return VERSION;
    }

    /** A planned chunk: a line range plus its symbol. cuts = preferred split lines inside it (statement starts). */
    private record Seg(int start, int end, String kind, String symbol, String symbolType, String signature,
                       TreeSet<Integer> cuts) {
        int lineCount() {
            return end - start + 1;
        }
    }

    @Override
    public List<CodeChunk> chunk(String path, String language, String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        CompilationUnit cu = parse(content);
        if (cu == null || cu.getTypes().isEmpty()) {
            return fallback.chunk(path, language, content);
        }
        String[] lines = content.split("\r?\n", -1);
        int n = lines.length;
        if (n > 0 && lines[n - 1].isEmpty()) {
            n--;
        }
        String[] src = java.util.Arrays.copyOf(lines, n);

        List<Seg> segs = new ArrayList<>();
        addImports(cu, segs);
        for (TypeDeclaration<?> type : cu.getTypes()) {
            collectType(type, "", src, segs);
        }
        if (segs.isEmpty()) {
            return fallback.chunk(path, language, content);
        }
        return emit(merge(segs, src), src);
    }

    private static CompilationUnit parse(String content) {
        try {
            ParserConfiguration config = new ParserConfiguration()
                    .setLanguageLevel(ParserConfiguration.LanguageLevel.BLEEDING_EDGE);
            ParseResult<CompilationUnit> result = new JavaParser(config).parse(content);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                return null;
            }
            return result.getResult().get();
        } catch (RuntimeException | StackOverflowError e) {
            return null; // hostile or pathological input: let the line chunker handle it
        }
    }

    // ---- planning ----------------------------------------------------------------------------------------

    private void addImports(CompilationUnit cu, List<Seg> segs) {
        int start = Integer.MAX_VALUE;
        int end = -1;
        for (Node n : cu.getImports()) {
            Optional<Range> r = n.getRange();
            if (r.isPresent()) {
                start = Math.min(start, r.get().begin.line);
                end = Math.max(end, r.get().end.line);
            }
        }
        if (end < 0) {
            return;
        }
        String pkg = null;
        if (cu.getPackageDeclaration().isPresent()) {
            Optional<Range> r = cu.getPackageDeclaration().get().getRange();
            if (r.isPresent()) {
                start = Math.min(start, r.get().begin.line);
            }
            pkg = cu.getPackageDeclaration().get().getNameAsString();
        }
        segs.add(new Seg(start, end, "imports", pkg, "imports", null, new TreeSet<>()));
    }

    private void collectType(TypeDeclaration<?> type, String prefix, String[] lines, List<Seg> segs) {
        String name = prefix.isEmpty() ? type.getNameAsString() : prefix + "." + type.getNameAsString();
        if (type.getRange().isEmpty()) {
            return;
        }
        int typeStart = startLine(type);
        int typeEnd = type.getRange().get().end.line;
        String kind = kindOf(type);

        List<BodyDeclaration<?>> members = new ArrayList<>(type.getMembers());
        int firstStructural = -1;
        for (int i = 0; i < members.size(); i++) {
            BodyDeclaration<?> m = members.get(i);
            if ((m instanceof CallableDeclaration || m instanceof TypeDeclaration) && m.getRange().isPresent()) {
                firstStructural = i;
                break;
            }
        }

        int headerEnd = firstStructural < 0 ? typeEnd : startLine(members.get(firstStructural)) - 1;
        headerEnd = trimBlankTail(lines, typeStart, headerEnd);
        if (headerEnd >= typeStart) {
            segs.add(new Seg(typeStart, headerEnd, "header", name, kind, memberSignatures(members), new TreeSet<>()));
        }
        if (firstStructural < 0) {
            return;
        }

        Seg pendingFields = null;
        for (int i = firstStructural; i < members.size(); i++) {
            BodyDeclaration<?> m = members.get(i);
            if (m.getRange().isEmpty()) {
                continue;
            }
            int start = startLine(m);
            int end = m.getRange().get().end.line;
            if (m instanceof CallableDeclaration<?> callable) {
                pendingFields = flush(segs, pendingFields);
                segs.add(new Seg(start, end, callable instanceof com.github.javaparser.ast.body.ConstructorDeclaration
                        ? "ctor" : "method", name + "." + callable.getNameAsString(),
                        callable instanceof com.github.javaparser.ast.body.ConstructorDeclaration ? "constructor" : "method",
                        signatureOf(callable), statementStarts(callable)));
            } else if (m instanceof TypeDeclaration<?> nested) {
                pendingFields = flush(segs, pendingFields);
                collectType(nested, name, lines, segs);
            } else {
                // field, initializer block, ...: consecutive ones form one "fields" chunk
                if (pendingFields == null) {
                    pendingFields = new Seg(start, end, "fields", name, "fields", null, new TreeSet<>());
                } else {
                    pendingFields = new Seg(pendingFields.start(), Math.max(pendingFields.end(), end), "fields", name,
                            "fields", null, new TreeSet<>());
                }
            }
        }
        flush(segs, pendingFields);
    }

    private static Seg flush(List<Seg> segs, Seg pending) {
        if (pending != null) {
            segs.add(pending);
        }
        return null;
    }

    private static String kindOf(TypeDeclaration<?> type) {
        if (type instanceof ClassOrInterfaceDeclaration c) {
            return c.isInterface() ? "interface" : "class";
        }
        if (type instanceof EnumDeclaration) {
            return "enum";
        }
        if (type instanceof AnnotationDeclaration) {
            return "annotation";
        }
        return type.getClass().getSimpleName().equals("RecordDeclaration") ? "record" : "class";
    }

    /** First line of a node including its attached Javadoc or comment. */
    private static int startLine(Node node) {
        int start = node.getRange().map(r -> r.begin.line).orElse(Integer.MAX_VALUE);
        if (node.getComment().isPresent() && node.getComment().get().getRange().isPresent()) {
            start = Math.min(start, node.getComment().get().getRange().get().begin.line);
        }
        return start;
    }

    private static int trimBlankTail(String[] lines, int start, int end) {
        int e = Math.min(end, lines.length);
        while (e >= start && lines[e - 1].isBlank()) {
            e--;
        }
        return e;
    }

    private static String signatureOf(CallableDeclaration<?> c) {
        try {
            return truncate(c.getDeclarationAsString(true, true, true));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Compact list of a type's own method signatures: embedded with the header so "what does X offer" can match. */
    private static String memberSignatures(List<BodyDeclaration<?>> members) {
        StringBuilder sb = new StringBuilder();
        for (BodyDeclaration<?> m : members) {
            if (m instanceof CallableDeclaration<?> c) {
                String s = signatureOf(c);
                if (s != null) {
                    if (sb.length() > 0) {
                        sb.append("; ");
                    }
                    sb.append(s);
                    if (sb.length() >= MAX_SIGNATURE_CHARS) {
                        break;
                    }
                }
            }
        }
        return sb.length() == 0 ? null : truncate(sb.toString());
    }

    private static String truncate(String s) {
        return s.length() <= MAX_SIGNATURE_CHARS ? s : s.substring(0, MAX_SIGNATURE_CHARS);
    }

    /** Begin lines of the top-level statements of a method body: good places to cut an oversized method. */
    private static TreeSet<Integer> statementStarts(CallableDeclaration<?> c) {
        TreeSet<Integer> cuts = new TreeSet<>();
        Optional<BlockStmt> body = c instanceof com.github.javaparser.ast.body.MethodDeclaration m
                ? m.getBody()
                : c instanceof com.github.javaparser.ast.body.ConstructorDeclaration k ? Optional.of(k.getBody()) : Optional.empty();
        body.ifPresent(b -> b.getStatements().forEach(s -> s.getRange().ifPresent(r -> cuts.add(startLineOfStatement(s, r)))));
        return cuts;
    }

    private static int startLineOfStatement(Node s, Range r) {
        return startLine(s) < r.begin.line ? startLine(s) : r.begin.line;
    }

    // ---- merging and emitting ----------------------------------------------------------------------------

    /** Merges runs of adjacent tiny methods/constructors, as long as the merged text still fits in maxChars. */
    private List<Seg> merge(List<Seg> segs, String[] lines) {
        List<Seg> out = new ArrayList<>();
        int i = 0;
        while (i < segs.size()) {
            Seg s = segs.get(i);
            if (!isSmallCallable(s)) {
                out.add(s);
                i++;
                continue;
            }
            int end = s.end();
            int j = i + 1;
            StringBuilder sigs = new StringBuilder(nullToEmpty(s.signature()));
            StringBuilder names = new StringBuilder(nullToEmpty(s.symbol()));
            while (j < segs.size() && isSmallCallable(segs.get(j)) && segs.get(j).start() > end
                    && textLength(lines, s.start(), segs.get(j).end()) <= maxChars) {
                end = segs.get(j).end();
                if (names.length() < MAX_SIGNATURE_CHARS) {
                    names.append(", ").append(nullToEmpty(segs.get(j).symbol()));
                }
                if (sigs.length() < MAX_SIGNATURE_CHARS) {
                    sigs.append("; ").append(nullToEmpty(segs.get(j).signature()));
                }
                j++;
            }
            if (j - i == 1) {
                out.add(s);
            } else {
                // all member names go into the symbol: it is searched by keyword and shown with citations
                out.add(new Seg(s.start(), end, "methods", truncate(names.toString()), "methods", truncate(sigs.toString()),
                        new TreeSet<>()));
            }
            i = j;
        }
        return out;
    }

    private boolean isSmallCallable(Seg s) {
        return (s.kind().equals("method") || s.kind().equals("ctor")) && s.lineCount() < smallMethodLines;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static long textLength(String[] lines, int start, int end) {
        long total = 0;
        for (int i = start; i <= end && i <= lines.length; i++) {
            total += lines[i - 1].length() + 1L;
        }
        return total;
    }

    private List<CodeChunk> emit(List<Seg> segs, String[] lines) {
        List<CodeChunk> out = new ArrayList<>();
        for (Seg s : segs) {
            int start = Math.max(1, s.start());
            int end = Math.min(lines.length, s.end());
            if (end < start) {
                continue;
            }
            if (textLength(lines, start, end) <= maxChars) {
                add(out, lines, start, end, s);
            } else {
                split(out, lines, start, end, s);
            }
        }
        return out;
    }

    private void split(List<CodeChunk> out, String[] lines, int start, int end, Seg s) {
        int from = start;
        while (from <= end) {
            int limit = from - 1;
            long total = 0;
            for (int i = from; i <= end; i++) {
                total += lines[i - 1].length() + 1L;
                if (total > maxChars) {
                    break;
                }
                limit = i;
            }
            if (limit < from) {
                emitLongLine(out, lines[from - 1], from, s);
                from++;
                continue;
            }
            int to = limit;
            if (limit < end) {
                Integer cut = s.cuts().floor(limit + 1);
                if (cut != null && cut > from) {
                    to = cut - 1;
                } else {
                    for (int i = limit; i > from; i--) {
                        if (lines[i - 1].isBlank()) {
                            to = i;
                            break;
                        }
                    }
                }
            }
            add(out, lines, from, to, s);
            from = to + 1;
        }
    }

    private void emitLongLine(List<CodeChunk> out, String line, int lineNo, Seg s) {
        if (line.isBlank()) {
            return;
        }
        for (int off = 0; off < line.length(); off += maxChars) {
            out.add(new CodeChunk(lineNo, lineNo, line.substring(off, Math.min(line.length(), off + maxChars)),
                    s.symbol(), s.symbolType(), s.signature()));
        }
    }

    private static void add(List<CodeChunk> out, String[] lines, int start, int end, Seg s) {
        StringBuilder sb = new StringBuilder();
        boolean anyText = false;
        for (int i = start; i <= end; i++) {
            if (i > start) {
                sb.append('\n');
            }
            sb.append(lines[i - 1]);
            anyText |= !lines[i - 1].isBlank();
        }
        if (anyText) {
            out.add(new CodeChunk(start, end, sb.toString(), s.symbol(), s.symbolType(), s.signature()));
        }
    }
}

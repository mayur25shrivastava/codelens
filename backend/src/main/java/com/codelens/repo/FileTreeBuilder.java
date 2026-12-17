package com.codelens.repo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds a nested tree from flat file paths. Directories sort before files, then by name (case-insensitive). */
public final class FileTreeBuilder {

    private static final Comparator<TreeNode> ORDER = Comparator
            .comparing((TreeNode n) -> n.type().equals("dir") ? 0 : 1)
            .thenComparing(n -> n.name().toLowerCase(java.util.Locale.ROOT))
            .thenComparing(TreeNode::name);

    private FileTreeBuilder() {}

    private static final class Dir {
        final String name;
        final String path;
        final Map<String, Dir> dirs = new LinkedHashMap<>();
        final List<TreeNode> files = new ArrayList<>();

        Dir(String name, String path) {
            this.name = name;
            this.path = path;
        }
    }

    public static TreeNode build(List<FileEntry> entries) {
        Dir root = new Dir("", "");
        for (FileEntry e : entries) {
            String[] parts = e.path().split("/");
            Dir current = root;
            StringBuilder pathSoFar = new StringBuilder();
            for (int i = 0; i < parts.length - 1; i++) {
                if (i > 0) {
                    pathSoFar.append('/');
                }
                pathSoFar.append(parts[i]);
                String dirPath = pathSoFar.toString();
                current = current.dirs.computeIfAbsent(parts[i], name -> new Dir(name, dirPath));
            }
            String fileName = parts[parts.length - 1];
            current.files.add(new TreeNode(fileName, e.path(), "file", e.sizeBytes(), e.language(), null));
        }
        return toNode(root);
    }

    private static TreeNode toNode(Dir dir) {
        List<TreeNode> children = new ArrayList<>();
        for (Dir d : dir.dirs.values()) {
            children.add(toNode(d));
        }
        children.addAll(dir.files);
        children.sort(ORDER);
        return new TreeNode(dir.name, dir.path, "dir", null, null, List.copyOf(children));
    }

    /** Line count with the same convention as the chunker: a trailing newline does not add a line. */
    public static int countLines(String content) {
        if (content == null || content.isEmpty()) {
            return 0;
        }
        int lines = 0;
        for (int i = 0; i < content.length(); i++) {
            if (content.charAt(i) == '\n') {
                lines++;
            }
        }
        return content.endsWith("\n") ? lines : lines + 1;
    }
}

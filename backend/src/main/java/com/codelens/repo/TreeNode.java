package com.codelens.repo;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/** Node in the file tree. type is "dir" or "file"; children only for dirs; size and language only for files. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TreeNode(String name, String path, String type, Long size, String language, List<TreeNode> children) {}

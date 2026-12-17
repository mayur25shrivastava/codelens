package com.codelens.repo;

/** A validated GitHub repository reference. All parts are lower-cased (GitHub names are case-insensitive). */
public record NormalizedRepoUrl(String owner, String name) {

    /** Canonical URL used as the unique key. */
    public String url() {
        return "https://github.com/" + owner + "/" + name;
    }

    /** URL passed to git. Built by us from validated parts, never from raw user input. */
    public String cloneUrl() {
        return url() + ".git";
    }
}

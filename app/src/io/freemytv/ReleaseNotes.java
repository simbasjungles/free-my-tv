package io.freemytv;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A release's notes as the TV shows them (Home Settings > What's new, #631): the summary and the lists for this kind of
 * TV, out of the Markdown on GitHub. Plain Java, so tests/ReleaseNotesTest.java runs it on a computer. Text only: a link
 * keeps its words, and nothing in the notes can open, load or run anything.
 *
 * Each line comes back with its kind in front: '#' a section's title, '-' a list item, ' ' a paragraph.
 */
final class ReleaseNotes {
    private ReleaseNotes() {}

    /** More than this is never kept (2.0's notes are 7 KB). */
    static final int MAX = 24_000;
    private static final int MAX_LINES = 80, MAX_LINE = 700;

    /** Sections left out on the TV: how to install, the web app's, the contributors' ("**Install**", "**LG and Samsung**"). */
    private static final Pattern SKIPPED = Pattern.compile("(?i)^(install|lg|samsung|for contributors|checksums)\\b.*");
    private static final Pattern TITLE = Pattern.compile("^(#{1,6}\\s+.+|\\*\\*[^*]+\\*\\*:?)$");
    private static final Pattern ITEM = Pattern.compile("^\\s*[-*+]\\s+.+");
    /** "(#571 by @AdvaitT17)", "(#396)", "(idea by @someone)": who and where, for GitHub. */
    private static final Pattern CREDIT = Pattern.compile("\\s*\\([^()]*(?:#\\d+|@[A-Za-z0-9-]+)[^()]*\\)");
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)"), LINK = Pattern.compile("\\[([^\\]]+)\\]\\([^)]*\\)"),
            COMMENT = Pattern.compile("(?s)<!--.*?-->"), TAG = Pattern.compile("</?[A-Za-z][^>]*>");

    static List<String> lines(String markdown) {
        List<String> out = new ArrayList<>();
        if (markdown == null) return out;
        String text = markdown.length() > MAX ? markdown.substring(0, MAX) : markdown;
        text = TAG.matcher(COMMENT.matcher(text.replace("\r", "")).replaceAll("")).replaceAll("");
        boolean skip = false;
        String title = null;   // written once its section has something to show
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (TITLE.matcher(line).matches()) {
                String name = clean(line.replaceFirst("^#{1,6}\\s+", "")).replaceFirst(":$", "");
                skip = SKIPPED.matcher(name).matches();
                title = skip ? null : name;
                continue;
            }
            boolean item = ITEM.matcher(raw).matches();
            // A paragraph with its own bold start ("**For contributors:** …") is a section of one line.
            String shown = clean(item ? line.replaceFirst("^[-*+]\\s+", "") : line);
            if (!item && line.startsWith("**")) {
                skip = false;
                title = null;
                if (SKIPPED.matcher(shown).matches()) continue;
            }
            if (skip || shown.isEmpty()) continue;
            if (title != null) out.add("#" + title);
            title = null;
            out.add((item ? "-" : " ") + (shown.length() > MAX_LINE ? shown.substring(0, MAX_LINE - 1).trim() + "…" : shown));
            if (out.size() >= MAX_LINES) break;
        }
        return out;
    }

    /** One line without Markdown's marks, links' addresses and GitHub's credits. */
    static String clean(String s) {
        s = LINK.matcher(IMAGE.matcher(s).replaceAll("")).replaceAll("$1");
        s = CREDIT.matcher(s).replaceAll("");
        s = s.replace("**", "").replace("`", "");
        s = s.replaceAll("(?<![A-Za-z0-9*])\\*([^*\\n]+)\\*(?![A-Za-z0-9*])", "$1");   // *italics*, not 3 * 4
        return s.replaceAll("\\s+([.,;:])(?=\\s|$)", "$1").replaceAll("[ \\t]{2,}", " ").trim();
    }
}

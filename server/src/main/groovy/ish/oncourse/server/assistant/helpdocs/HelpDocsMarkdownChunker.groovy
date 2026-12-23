/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY;
 * without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 * See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.helpdocs

import groovy.json.JsonSlurper
import groovy.transform.CompileStatic

import java.util.regex.Matcher

/**
 * Splits a help-docs page, in the Markdown that readme.io serves at {@code <page>.md}, into passages by heading:
 * the page title is the level 1 heading, and every level 2 or 3 heading starts a passage. A passage longer than
 * {@link #MAX_CHARS} is split between paragraphs. Readme blocks ({@code [block:callout]...[/block]}) keep their text,
 * images are dropped, links keep their text, and headings inside code blocks are code, not headings.
 */
@CompileStatic
class HelpDocsMarkdownChunker {

    static final int MAX_CHARS = 1500

    static final String PAGE_NOT_FOUND = 'Page not found'

    /**
     * @param markdown the page
     * @param pageUrl public URL of the page, e.g. https://ishoncourse.readme.io/docs/cancelling-a-class
     * @param fallbackTitle title of the page if it has no level 1 heading, e.g. from the docs index
     * @return passages of the page in order, none for a "Page not found" page
     */
    static List<HelpDocsChunk> chunk(String markdown, String pageUrl, String fallbackTitle) {
        String body = stripFrontMatter((markdown ?: '').replace('\r\n', '\n'))
        if (body.trim().startsWith(PAGE_NOT_FOUND)) {
            return []
        }

        Page page = new Page()
        boolean inFence = false
        String fence = null
        String[] lines = body.split('\n', -1)
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i]
            String trimmed = line.trim()
            if (inFence) {
                if (trimmed.startsWith(fence)) {
                    inFence = false
                    page.current.lines.add('')
                } else if (trimmed) {
                    page.current.lines.add(trimmed)
                }
                continue
            }
            Matcher fenceStart = trimmed =~ /^(```|~~~)/
            if (fenceStart.find()) {
                inFence = true
                fence = fenceStart.group(1)
                page.current.lines.add('')
                continue
            }
            if (trimmed.startsWith('[block:')) {
                if (trimmed.contains('[/block]')) {
                    readmeBlock(trimmed, page)
                    continue
                }
                int end = closingLine(lines, i + 1)
                if (end >= 0) {
                    readmeBlock(lines[i..end].join('\n').trim(), page)
                    i = end
                    continue
                }
                // a block that is never closed is text, so the rest of the page isn't lost in it
            }
            Matcher heading = trimmed =~ /^(#{1,3})\s+(.+?)\s*#*$/
            if (heading.matches()) {
                page.heading(heading.group(1).length(), inline(heading.group(2)))
                continue
            }
            page.current.lines.add(inline(line))
        }

        String title = page.title ?: fallbackTitle?.trim() ?: pageUrl.replaceAll(/.*\//, '')
        List<HelpDocsChunk> chunks = new ArrayList<>()
        for (Section section : page.sections) {
            String text = sectionText(section.lines)
            if (!text) {
                continue
            }
            String url = section.heading ? "${pageUrl}#${anchor(section.heading)}".toString() : pageUrl
            for (String part : split(text)) {
                chunks.add(new HelpDocsChunk(title, section.heading, url, part, null))
            }
        }
        return chunks
    }

    /**
     * @return the anchor readme.io gives a heading, e.g. "Reporting on cancelled classes" -> reporting-on-cancelled-classes
     */
    static String anchor(String heading) {
        return heading.toLowerCase(Locale.ROOT)
                .replaceAll(/[^\p{L}\p{N}\s-]/, '')
                .trim()
                .replaceAll(/[\s-]+/, '-')
    }

    /**
     * Finds the line that closes the readme block opened just before the index: the next [/block] before another
     * block opens, outside code fences.
     *
     * @return index of the closing line, or -1 if the block is never closed
     */
    static int closingLine(String[] lines, int from) {
        String fence = null
        for (int i = from; i < lines.length; i++) {
            String trimmed = lines[i].trim()
            if (fence != null) {
                if (trimmed.startsWith(fence)) {
                    fence = null
                }
                continue
            }
            if (trimmed.startsWith('```') || trimmed.startsWith('~~~')) {
                fence = trimmed.substring(0, 3)
                continue
            }
            if (trimmed.contains('[/block]')) {
                return i
            }
            if (trimmed.startsWith('[block:')) {
                return -1
            }
        }
        return -1
    }

    private static String stripFrontMatter(String markdown) {
        if (markdown.startsWith('---\n')) {
            int end = markdown.indexOf('\n---', 4)
            if (end >= 0) {
                int next = markdown.indexOf('\n', end + 4)
                return next < 0 ? '' : markdown.substring(next + 1)
            }
        }
        return markdown
    }

    /**
     * Keeps the text of a readme block: a callout's title and body, a code block's code, a table's cells, the text of
     * HTML. An api-header block is a heading. Images, embeds and the other blocks are dropped.
     */
    private static void readmeBlock(String raw, Page page) {
        Matcher m = raw =~ /(?s)^\[block:([\w-]+)\](.*?)\[\/block\]/
        if (!m.find()) {
            return
        }
        String type = m.group(1)
        Object json
        try {
            json = new JsonSlurper().parseText(m.group(2).trim())
        } catch (RuntimeException ignored) {
            return
        }
        if (!(json instanceof Map)) {
            return
        }
        Map data = json as Map
        switch (type) {
            case 'api-header':
                if (data.title instanceof String) {
                    page.heading(2, inline(data.title as String))
                }
                break
            case 'callout':
                page.current.lines.add('')
                [data.title, data.body].each { Object text ->
                    if (text instanceof String) {
                        (text as String).split('\n').each { String line -> page.current.lines.add(inline(line)) }
                    }
                }
                page.current.lines.add('')
                break
            case 'code':
                page.current.lines.add('')
                (data.codes instanceof List ? data.codes as List : []).each { Object code ->
                    Object text = code instanceof Map ? (code as Map).code : null
                    if (text instanceof String) {
                        (text as String).split('\n').each { String line -> if (line.trim()) page.current.lines.add(line.trim()) }
                    }
                }
                page.current.lines.add('')
                break
            case 'parameters':
                page.current.lines.add('')
                Map cells = data.data instanceof Map ? data.data as Map : [:]
                // cells are keyed row-column, e.g. h-0 for the header row, 0-1 for the first row's second column
                Map<String, Map<Integer, String>> rows = new LinkedHashMap<>()
                cells.each { Object key, Object value ->
                    Matcher cell = key.toString() =~ /^(h|\d+)-(\d+)$/
                    if (cell.matches()) {
                        rows.computeIfAbsent(cell.group(1), { new TreeMap<Integer, String>() })
                                .put(cell.group(2) as Integer, inline(String.valueOf(value)))
                    }
                }
                List<String> order = rows.keySet().sort { String row -> row == 'h' ? -1 : (row as Integer) }
                order.each { String row -> page.current.lines.add(rows.get(row).values().join(' | ')) }
                page.current.lines.add('')
                break
            case 'html':
                if (data.html instanceof String) {
                    page.current.lines.add('')
                    (data.html as String).split('\n').each { String line -> page.current.lines.add(inline(line)) }
                    page.current.lines.add('')
                }
                break
            default:
                break
        }
    }

    /**
     * Markdown and HTML of one line reduced to its text.
     */
    static String inline(String line) {
        String text = line
                .replaceAll(/!\[[^\]]*\]\([^)]*\)/, '')
                .replaceAll(/\[([^\]]*)\]\([^)]*\)/, '$1')
                .replaceAll(/<[^>]+>/, '')
                .replace('&nbsp;', ' ')
                .replace('&lt;', '<')
                .replace('&gt;', '>')
                .replace('&quot;', '"')
                .replace('&amp;', '&')
                .replace('**', '')
                .replace('__', '')
                .replaceAll(/(?<![\w*])\*(?!\s)([^*\n]+?)(?<!\s)\*(?![\w*])/, '$1')
                .replaceAll(/^\s*#{4,6}\s+/, '')
                .replaceAll(/\\$/, '')
        // a table's separator row
        if (text ==~ /\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?\s*/) {
            return ''
        }
        return text.trim()
    }

    /**
     * Lines joined into paragraphs separated by a blank line.
     */
    private static String sectionText(List<String> lines) {
        StringBuilder text = new StringBuilder()
        boolean blank = false
        for (String line : lines) {
            if (!line) {
                blank = text.length() > 0
                continue
            }
            if (text.length() > 0) {
                text.append(blank ? '\n\n' : '\n')
            }
            text.append(line)
            blank = false
        }
        return text.toString()
    }

    /**
     * @return the text in parts of at most {@link #MAX_CHARS}, split between paragraphs, or between sentences or words
     * of a paragraph that is longer
     */
    static List<String> split(String text) {
        if (text.length() <= MAX_CHARS) {
            return [text]
        }
        List<String> pieces = new ArrayList<>()
        for (String paragraph : text.split(/\n\n/)) {
            if (paragraph.length() <= MAX_CHARS) {
                pieces.add(paragraph)
                continue
            }
            String rest = paragraph
            while (rest.length() > MAX_CHARS) {
                int cut = rest.lastIndexOf('. ', MAX_CHARS - 1)
                if (cut < MAX_CHARS.intdiv(2)) {
                    cut = rest.lastIndexOf(' ', MAX_CHARS - 1)
                }
                cut = cut < MAX_CHARS.intdiv(2) ? MAX_CHARS : cut + 1
                pieces.add(rest.substring(0, cut).trim())
                rest = rest.substring(cut).trim()
            }
            if (rest) {
                pieces.add(rest)
            }
        }

        List<String> parts = new ArrayList<>()
        StringBuilder part = new StringBuilder()
        for (String piece : pieces) {
            if (part.length() > 0 && part.length() + 2 + piece.length() > MAX_CHARS) {
                parts.add(part.toString())
                part.setLength(0)
            }
            if (part.length() > 0) {
                part.append('\n\n')
            }
            part.append(piece)
        }
        if (part.length() > 0) {
            parts.add(part.toString())
        }
        return parts
    }

    private static class Section {
        final String heading
        final List<String> lines = new ArrayList<>()

        Section(String heading) {
            this.heading = heading
        }
    }

    private static class Page {
        String title
        final List<Section> sections = new ArrayList<>([new Section(null)])

        Section getCurrent() {
            return sections.get(sections.size() - 1)
        }

        /**
         * The first level 1 heading is the title of the page, the others start a passage.
         */
        void heading(int level, String text) {
            if (!text) {
                return
            }
            if (level == 1 && title == null) {
                title = text
                return
            }
            sections.add(new Section(text))
        }
    }
}

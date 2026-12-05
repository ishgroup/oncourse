/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.helpdocs

import groovy.transform.CompileStatic
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

import java.nio.charset.StandardCharsets

@CompileStatic
class HelpDocsMarkdownChunkerTest {

    static final String BASE = 'https://ishoncourse.readme.io/docs/'

    static String page(String name) {
        InputStream input = HelpDocsMarkdownChunkerTest.getResourceAsStream("/ish/oncourse/server/assistant/helpdocs/pages/${name}.md")
        return new String(input.bytes, StandardCharsets.UTF_8)
    }

    @Test
    void pageIsSplitByHeadingWithTitleAndAnchors() {
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(page('cancelling-a-class'), BASE + 'cancelling-a-class', 'From index')

        Assertions.assertEquals(2, chunks.size())
        chunks.each { HelpDocsChunk it -> Assertions.assertEquals('Cancelling a Class', it.title) }

        HelpDocsChunk intro = chunks[0]
        Assertions.assertNull(intro.section)
        Assertions.assertEquals(BASE + 'cancelling-a-class', intro.url)
        Assertions.assertTrue(intro.text.startsWith('If your class is not financially viable'), intro.text)
        // bold markers are dropped, list items kept
        Assertions.assertTrue(intro.text.contains('in the Classes window'), intro.text)
        Assertions.assertTrue(intro.text.contains('2. Send credit note email (ticked by default).'), intro.text)
        // the callout keeps its text, the image block and the front matter are dropped
        Assertions.assertTrue(intro.text.contains("Cancelled classes can't be restored"), intro.text)
        Assertions.assertTrue(intro.text.contains('Duplicate it instead.'), intro.text)
        Assertions.assertFalse(intro.text.contains('Figure 255'), intro.text)
        Assertions.assertFalse(intro.text.contains('agentTools'), intro.text)

        HelpDocsChunk reporting = chunks[1]
        Assertions.assertEquals('Reporting on cancelled classes', reporting.section)
        Assertions.assertEquals(BASE + 'cancelling-a-class#reporting-on-cancelled-classes', reporting.url)
        // a link keeps its text, an image is dropped
        Assertions.assertTrue(reporting.text.contains('See the reports page for more.'), reporting.text)
        Assertions.assertFalse(reporting.text.contains('files.readme.io'), reporting.text)
        Assertions.assertFalse(reporting.text.contains('https://'), reporting.text)
    }

    @Test
    void headingInCodeIsCodeAndLevelThreeStartsAPassage() {
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(page('enrolling-students'), BASE + 'enrolling-students', null)

        Assertions.assertEquals([null, 'Enrolling from the Checkout', 'Transferring an enrolment'], chunks*.section)
        Assertions.assertTrue(chunks[1].text.contains('# not a heading: a comment in code'), chunks[1].text)
        Assertions.assertEquals(BASE + 'enrolling-students#transferring-an-enrolment', chunks[2].url)
    }

    @Test
    void tableSeparatorIsDropped() {
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(page('user-roles'), BASE + 'user-roles', null)

        Assertions.assertEquals(2, chunks.size())
        Assertions.assertTrue(chunks[1].text.contains('| Classes | Edit |'), chunks[1].text)
        Assertions.assertFalse(chunks[1].text.contains('---'), chunks[1].text)
    }

    @Test
    void pageNotFoundHasNoPassages() {
        Assertions.assertEquals([], HelpDocsMarkdownChunker.chunk(page('missing-page'), BASE + 'missing-page', 'Missing'))
        Assertions.assertEquals([], HelpDocsMarkdownChunker.chunk('', BASE + 'empty', 'Empty'))
    }

    @Test
    void titleComesFromTheIndexWithoutALevelOneHeading() {
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk('Some text.\n\n## Part\n\nMore text.', BASE + 'page', 'Index title')

        Assertions.assertEquals(['Index title', 'Index title'], chunks*.title)
        Assertions.assertEquals([null, 'Part'], chunks*.section)
    }

    @Test
    void readmeBlocksKeepTheirText() {
        String markdown = '''\
# Page
[block:api-header]
{"title": "Old style heading"}
[/block]
[block:code]{"codes": [{"code": "enrolmentCount < 10", "language": "text"}]}[/block]
[block:parameters]
{"data": {"h-0": "Field", "h-1": "Meaning", "0-0": "code", "0-1": "Class code", "1-0": "fee", "1-1": "Fee"}, "cols": 2, "rows": 2}
[/block]
[block:html]{"html": "<p>Ask <b>support</b></p>"}[/block]
[block:embed]{"url": "https://www.youtube.com/watch"}[/block]
'''
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(markdown, BASE + 'page', null)

        Assertions.assertEquals(1, chunks.size())
        Assertions.assertEquals('Old style heading', chunks[0].section)
        Assertions.assertEquals('enrolmentCount < 10\n\nField | Meaning\ncode | Class code\nfee | Fee\n\nAsk support', chunks[0].text)
    }

    @Test
    void blockThatIsNeverClosedIsText() {
        String markdown = '# Page\n\nIntro.\n\n[block:callout]\n{"title": "Broken"\n\n## Later heading\n\nLater text.\n'
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(markdown, BASE + 'page', null)

        Assertions.assertEquals([null, 'Later heading'], chunks*.section)
        Assertions.assertEquals('Later text.', chunks[1].text)
        Assertions.assertTrue(chunks[0].text.startsWith('Intro.'), chunks[0].text)
    }

    @Test
    void blockIsClosedOnlyBeforeTheNextBlockOpens() {
        // the first block is never closed: the [/block] after it closes the second one
        String markdown = '''\
# Page

[block:callout]
{"title": "Broken"

## Later heading

[block:callout]
{"title": "Kept", "body": "Second block."}
[/block]
'''
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(markdown, BASE + 'page', null)

        Assertions.assertEquals([null, 'Later heading'], chunks*.section)
        Assertions.assertEquals('Kept\nSecond block.', chunks[1].text)
    }

    @Test
    void blockIsNotClosedInsideCode() {
        String markdown = '''\
# Page

[block:callout]
{"title": "Broken"

```
[/block] in code
```

## Later heading

Later text.
'''
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(markdown, BASE + 'page', null)

        Assertions.assertEquals([null, 'Later heading'], chunks*.section)
        Assertions.assertTrue(chunks[0].text.contains('[/block] in code'), chunks[0].text)
        Assertions.assertEquals('Later text.', chunks[1].text)
        Assertions.assertEquals(-1, HelpDocsMarkdownChunker.closingLine(markdown.split('\n'), 3))
        Assertions.assertEquals(4, HelpDocsMarkdownChunker.closingLine(['{"x": 1}', '```', '[/block]', '```', '[/block]'] as String[], 0))
    }

    @Test
    void longSectionIsSplitBetweenParagraphs() {
        String paragraph = ('Classes are scheduled in sessions. ' * 20).trim()
        String markdown = "# Long\n\n## Part\n\n${([paragraph] * 6).join('\n\n')}".toString()
        List<HelpDocsChunk> chunks = HelpDocsMarkdownChunker.chunk(markdown, BASE + 'long', null)

        Assertions.assertTrue(chunks.size() > 1)
        chunks.each { HelpDocsChunk it ->
            Assertions.assertTrue(it.text.length() <= HelpDocsMarkdownChunker.MAX_CHARS, "${it.text.length()}")
            Assertions.assertEquals('Part', it.section)
            Assertions.assertEquals(BASE + 'long#part', it.url)
        }
        Assertions.assertEquals(([paragraph] * 6).join(''), chunks*.text.join('').replace('\n\n', ''))
    }

    @Test
    void longParagraphIsSplitBetweenSentences() {
        String text = ('A very long sentence about sessions and rooms. ' * 80).trim()
        List<String> parts = HelpDocsMarkdownChunker.split(text)

        Assertions.assertTrue(parts.size() > 1)
        parts.each { String it ->
            Assertions.assertTrue(it.length() <= HelpDocsMarkdownChunker.MAX_CHARS)
            Assertions.assertTrue(it.endsWith('.'), it)
        }
    }

    @Test
    void anchorIsTheReadmeSlug() {
        Assertions.assertEquals('reporting-on-cancelled-classes', HelpDocsMarkdownChunker.anchor('Reporting on cancelled classes'))
        Assertions.assertEquals('what-can-you-edit-in-user-roles', HelpDocsMarkdownChunker.anchor('What can you edit in User Roles?'))
        Assertions.assertEquals('tags-and-tag-groups', HelpDocsMarkdownChunker.anchor('Tags - and  Tag Groups'))
    }
}

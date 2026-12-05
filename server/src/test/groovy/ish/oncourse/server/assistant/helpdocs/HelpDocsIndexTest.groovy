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

@CompileStatic
class HelpDocsIndexTest {

    static HelpDocsChunk chunk(String title, String section, String text, List<Float> embedding = null) {
        return new HelpDocsChunk(title, section, "https://docs.example.test/docs/${title.toLowerCase().replace(' ', '-')}".toString(),
                text, embedding == null ? null : embedding as float[])
    }

    static HelpDocsIndex keywordIndex() {
        return new HelpDocsIndex('124.2', 'fixture', null, null, 0, [
                chunk('User Roles', null, 'Roles decide what each user can view or edit.'),
                chunk('Cancelling a Class', null, 'Select the class and choose Cancel class from the cogwheel. Students are refunded.'),
                chunk('Enrolling Students', 'Transferring an enrolment', 'Choose Transfer to move an enrolment to another class.'),
                chunk('Timetable', null, 'The timetable shows sessions of every class by day.'),
        ])
    }

    @Test
    void keywordRankingPrefersTheMatchingTitleAndStems() {
        List<HelpDocsHit> hits = keywordIndex().search('How do I cancel a class?', null, 5)

        Assertions.assertEquals('Cancelling a Class', hits[0].chunk.title)
        Assertions.assertEquals(1d, hits[0].keywordScore, 1e-9d)
        Assertions.assertEquals(0d, hits[0].similarity, 1e-9d)
        // "class" alone matches the other class passages, below it, the shorter one first
        Assertions.assertEquals(['Cancelling a Class', 'Timetable', 'Enrolling Students'], hits*.chunk*.title)
        Assertions.assertTrue(hits[1].score < hits[0].score)
    }

    @Test
    void passageWithoutAnyMatchIsLeftOut() {
        Assertions.assertEquals([], keywordIndex().search('invoice payment plan', null, 5))
        Assertions.assertEquals([], keywordIndex().search('', null, 5))
    }

    @Test
    void limitCapsThePassages() {
        Assertions.assertEquals(1, keywordIndex().search('class', null, 1).size())
        Assertions.assertEquals(3, keywordIndex().search('class', null, 3).size())
        Assertions.assertEquals([], keywordIndex().search('class', null, 0))
    }

    @Test
    void embeddingsFindAPassageWithoutTheQueryWords() {
        HelpDocsIndex index = new HelpDocsIndex('124.2', 'fixture', null, 'test-model', 3, [
                chunk('Cancelling a Class', null, 'Select the class and choose Cancel class.', [1f, 0f, 0f]),
                chunk('Payment Plans', null, 'Add instalments to the invoice.', [0f, 1f, 0f]),
                chunk('Refunds', null, 'Refund a student from Payment out.', [0.8f, 0.6f, 0f]),
        ])

        List<HelpDocsHit> hits = index.search('stop a course from running', [1f, 0f, 0f] as float[], 5)

        // no keyword matches: ranked by similarity, and Payment Plans is below the minimum similarity
        Assertions.assertEquals(['Cancelling a Class', 'Refunds'], hits*.chunk*.title)
        Assertions.assertEquals(1d, hits[0].similarity, 1e-6d)
        Assertions.assertEquals(0.8d, hits[1].similarity, 1e-6d)
    }

    @Test
    void hybridScoreCombinesKeywordsAndEmbeddings() {
        HelpDocsIndex index = new HelpDocsIndex('124.2', 'fixture', null, 'test-model', 3, [
                chunk('Refunds', null, 'Refund a student from Payment out.', [0f, 1f, 0f]),
                chunk('Cancelling a Class', null, 'Cancel the class; students get credit notes to refund later.', [1f, 0f, 0f]),
        ])

        // "refund" matches both by keywords, Refunds more; the embedding of the query is the cancelling passage's
        List<HelpDocsHit> keywordsOnly = index.search('refund', null, 5)
        List<HelpDocsHit> hybrid = index.search('refund', [1f, 0f, 0f] as float[], 5)

        Assertions.assertEquals('Refunds', keywordsOnly[0].chunk.title)
        Assertions.assertEquals('Cancelling a Class', hybrid[0].chunk.title)
        Assertions.assertEquals(2, hybrid.size())
        Assertions.assertEquals(HelpDocsIndex.KEYWORD_WEIGHT * hybrid[0].keywordScore + (1 - HelpDocsIndex.KEYWORD_WEIGHT), hybrid[0].score, 1e-9d)
    }

    @Test
    void queryEmbeddingOfAnotherLengthRanksByKeywords() {
        HelpDocsIndex index = new HelpDocsIndex('124.2', 'fixture', null, 'test-model', 3, [
                chunk('Refunds', null, 'Refund a student.', [0f, 1f, 0f]),
        ])

        List<HelpDocsHit> hits = index.search('refund', [1f, 0f] as float[], 5)

        Assertions.assertEquals(1, hits.size())
        Assertions.assertEquals(1d, hits[0].score, 1e-9d)
    }

    @Test
    void hasEmbeddingsOfTheIndexModelOnly() {
        HelpDocsIndex index = new HelpDocsIndex('124.2', 'fixture', null, 'test-model', 3, [
                chunk('Refunds', null, 'Refund a student.', [0f, 1f, 0f]),
        ])

        Assertions.assertTrue(index.hasEmbeddingsOf('test-model'))
        Assertions.assertFalse(index.hasEmbeddingsOf('amazon.titan-embed-text-v2:0'))
        Assertions.assertFalse(index.hasEmbeddingsOf(null))
        Assertions.assertFalse(keywordIndex().hasEmbeddingsOf(null))
    }

    @Test
    void indexIsWrittenAndReadBack() {
        HelpDocsIndex index = new HelpDocsIndex('124.2', 'https://ishoncourse.readme.io/llms.txt', '2026-12-01T00:00:00Z',
                'test-model', 3, [
                chunk('Refunds', 'Refunding a payment', 'Refund a student.', [0.25f, -0.5f, 1f]),
                chunk('Timetable', null, 'Sessions by day.', [1f, 0f, 0f]),
        ])
        ByteArrayOutputStream out = new ByteArrayOutputStream()
        index.write(out)
        byte[] bytes = out.toByteArray()
        // gzipped
        Assertions.assertEquals(0x1f, bytes[0] & 0xff)
        Assertions.assertEquals(0x8b, bytes[1] & 0xff)

        HelpDocsIndex read = HelpDocsIndex.read(new ByteArrayInputStream(bytes))

        Assertions.assertEquals('124.2', read.release)
        Assertions.assertEquals('https://ishoncourse.readme.io/llms.txt', read.source)
        Assertions.assertEquals('test-model', read.embeddingModel)
        Assertions.assertEquals(3, read.dimensions)
        Assertions.assertEquals(['Refunds', 'Timetable'], read.chunks*.title)
        Assertions.assertEquals(['Refunding a payment', null], read.chunks*.section)
        Assertions.assertEquals(index.chunks*.url, read.chunks*.url)
        Assertions.assertEquals(index.chunks*.text, read.chunks*.text)
        Assertions.assertArrayEquals([0.25f, -0.5f, 1f] as float[], read.chunks[0].embedding, 0f)
    }

    @Test
    void invalidIndexIsRefused() {
        Assertions.assertThrows(IllegalArgumentException, {
            HelpDocsIndex.read(new ByteArrayInputStream('{"format": 2, "release": "1", "chunks": []}'.bytes))
        })
        Assertions.assertThrows(IllegalArgumentException, {
            HelpDocsIndex.read(new ByteArrayInputStream('{"format": 1, "release": "1", "chunks": [{"title": "No url"}]}'.bytes))
        })
        Assertions.assertThrows(IllegalArgumentException, {
            HelpDocsIndex.read(new ByteArrayInputStream('[]'.bytes))
        })
    }

    @Test
    void termsDropCommonWordsAndShareStems() {
        Assertions.assertEquals(['cancel', 'class'], HelpDocsText.terms('How do I cancel a class?'))
        Assertions.assertEquals(['cancel', 'cancel', 'cancel'], HelpDocsText.terms('cancelled cancelling cancels'))
        Assertions.assertEquals(['class', 'enrolment', 'activity', 'process', '2026'], HelpDocsText.terms('Classes enrolments activities processing 2026'))
    }

    @Test
    void vectorsAreEncodedAndCompared() {
        float[] vector = [0.5f, -1.25f, 3f] as float[]

        Assertions.assertArrayEquals(vector, HelpDocsVectors.decode(HelpDocsVectors.encode(vector)), 0f)
        Assertions.assertEquals(1d, HelpDocsVectors.cosine(vector, vector), 1e-6d)
        Assertions.assertEquals(0d, HelpDocsVectors.cosine([1f, 0f] as float[], [0f, 1f] as float[]), 1e-9d)
        Assertions.assertEquals(0d, HelpDocsVectors.cosine([1f, 0f] as float[], [1f, 0f, 0f] as float[]), 1e-9d)
        Assertions.assertEquals(1d, HelpDocsVectors.cosine(HelpDocsVectors.normalize(vector), vector), 1e-6d)
        float[] unit = HelpDocsVectors.normalize(vector)
        double length = 0
        for (float v : unit) {
            length += v * v
        }
        Assertions.assertEquals(1d, Math.sqrt(length), 1e-6d)
    }
}

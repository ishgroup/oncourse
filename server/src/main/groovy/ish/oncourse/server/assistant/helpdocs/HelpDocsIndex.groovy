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

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import groovy.transform.CompileStatic

import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * The help-docs passages of one onCourse release, with their embeddings, searched in memory. The search is hybrid:
 * a BM25 keyword score and the cosine similarity of the embeddings, each relative to the best passage of the query,
 * weigh half each. Without a query embedding of the index's model it ranks by keywords only.
 * <p>
 * The index file is JSON, gzipped: format, release, source, createdAt, embeddingModel, dimensions, and chunks with
 * title, section, url, text and embedding (Base64 of little-endian 32-bit floats). See
 * docs/assistant-help-docs-index.md.
 */
@CompileStatic
class HelpDocsIndex {

    static final int FORMAT = 1

    static final double K1 = 1.2d
    static final double B = 0.75d
    static final double KEYWORD_WEIGHT = 0.5d

    /**
     * A passage less similar than this to the query is no semantic match: an unrelated text still has a small
     * similarity.
     */
    static final double MIN_SIMILARITY = 0.2d

    final String release
    final String source
    final String createdAt
    final String embeddingModel
    final int dimensions
    final List<HelpDocsChunk> chunks

    private final List<Map<String, Integer>> termCounts = new ArrayList<>()
    private final int[] lengths
    private final Map<String, Integer> documentCounts = new HashMap<>()
    private final double averageLength

    HelpDocsIndex(String release, String source, String createdAt, String embeddingModel, int dimensions,
                  List<HelpDocsChunk> chunks) {
        this.release = release
        this.source = source
        this.createdAt = createdAt
        this.embeddingModel = embeddingModel
        this.dimensions = dimensions
        this.chunks = Collections.unmodifiableList(new ArrayList<HelpDocsChunk>(chunks))

        lengths = new int[this.chunks.size()]
        long total = 0
        this.chunks.eachWithIndex { HelpDocsChunk chunk, int i ->
            // the title and heading count twice: a passage under a matching heading is about it
            List<String> terms = HelpDocsText.terms("${chunk.title} ${chunk.section ?: ''}".toString())
            terms = terms + terms + HelpDocsText.terms(chunk.text)
            Map<String, Integer> counts = new HashMap<>()
            terms.each { String term -> counts.merge(term, 1, { Integer a, Integer b -> a + b }) }
            counts.keySet().each { String term -> documentCounts.merge(term, 1, { Integer a, Integer b -> a + b }) }
            termCounts.add(counts)
            lengths[i] = terms.size()
            total += terms.size()
        }
        averageLength = this.chunks.empty ? 1d : Math.max(1d, total / (double) this.chunks.size())
    }

    /**
     * @return true if the passages have embeddings of this model, so a query embedded with it can be compared
     */
    boolean hasEmbeddingsOf(String modelId) {
        return modelId != null && modelId == embeddingModel && dimensions > 0 && !chunks.empty &&
                chunks.every { HelpDocsChunk it -> it.embedding != null && it.embedding.length == dimensions }
    }

    /**
     * @param queryEmbedding embedding of the query by {@link #embeddingModel}, or null to rank by keywords only
     * @param limit most passages to return
     * @return the best passages, best first. A passage must match a keyword of the query or be similar enough to it
     */
    List<HelpDocsHit> search(String query, float[] queryEmbedding, int limit) {
        if (limit <= 0 || chunks.empty) {
            return []
        }
        Set<String> queryTerms = new LinkedHashSet<>(HelpDocsText.terms(query))
        boolean semantic = queryEmbedding != null && queryEmbedding.length == dimensions && hasEmbeddingsOf(embeddingModel)

        double[] keyword = new double[chunks.size()]
        double[] similarity = new double[chunks.size()]
        double bestKeyword = 0d
        double bestSimilarity = 0d
        for (int i = 0; i < chunks.size(); i++) {
            keyword[i] = bm25(queryTerms, i)
            bestKeyword = Math.max(bestKeyword, keyword[i])
            if (semantic) {
                similarity[i] = HelpDocsVectors.cosine(queryEmbedding, chunks.get(i).embedding)
                bestSimilarity = Math.max(bestSimilarity, similarity[i])
            }
        }

        List<HelpDocsHit> hits = new ArrayList<>()
        for (int i = 0; i < chunks.size(); i++) {
            double keywordScore = bestKeyword > 0d ? keyword[i] / bestKeyword : 0d
            double score
            if (semantic) {
                double semanticScore = similarity[i] >= MIN_SIMILARITY && bestSimilarity > 0d ? similarity[i] / bestSimilarity : 0d
                score = KEYWORD_WEIGHT * keywordScore + (1d - KEYWORD_WEIGHT) * semanticScore
            } else {
                score = keywordScore
            }
            if (score > 0d) {
                hits.add(new HelpDocsHit(chunks.get(i), score, keywordScore, similarity[i]))
            }
        }
        // stable: equal scores keep the order of the docs
        hits.sort { HelpDocsHit a, HelpDocsHit b -> b.score <=> a.score }
        return hits.size() > limit ? new ArrayList<HelpDocsHit>(hits.subList(0, limit)) : hits
    }

    private double bm25(Set<String> queryTerms, int i) {
        Map<String, Integer> counts = termCounts.get(i)
        double score = 0d
        for (String term : queryTerms) {
            Integer count = counts.get(term)
            if (count == null) {
                continue
            }
            int df = documentCounts.get(term)
            double idf = Math.log(1d + (chunks.size() - df + 0.5d) / (df + 0.5d))
            score += idf * count * (K1 + 1d) / (count + K1 * (1d - B + B * lengths[i] / averageLength))
        }
        return score
    }

    /**
     * Writes the index as gzipped JSON.
     */
    void write(OutputStream out) {
        Map<String, Object> json = [
                format        : FORMAT,
                release       : release,
                source        : source,
                createdAt     : createdAt,
                embeddingModel: embeddingModel,
                dimensions    : dimensions,
                chunks        : chunks.collect { HelpDocsChunk it ->
                    [title    : it.title,
                     section  : it.section,
                     url      : it.url,
                     text     : it.text,
                     embedding: it.embedding == null ? null : HelpDocsVectors.encode(it.embedding)]
                },
        ] as Map<String, Object>
        GZIPOutputStream gzip = new GZIPOutputStream(out)
        Writer writer = new OutputStreamWriter(gzip, StandardCharsets.UTF_8)
        writer.write(JsonOutput.toJson(json))
        writer.flush()
        gzip.finish()
    }

    /**
     * Reads an index file, gzipped or plain JSON.
     *
     * @throws IllegalArgumentException if it isn't a valid index
     */
    static HelpDocsIndex read(InputStream input) {
        BufferedInputStream buffered = new BufferedInputStream(input)
        buffered.mark(2)
        int first = buffered.read()
        int second = buffered.read()
        buffered.reset()
        boolean gzipped = first == 0x1f && second == 0x8b
        Reader reader = new InputStreamReader(gzipped ? new GZIPInputStream(buffered) : buffered, StandardCharsets.UTF_8)

        Object parsed = new JsonSlurper().parse(reader)
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException('A help-docs index must be a JSON object')
        }
        Map json = parsed as Map
        if (json.format != FORMAT) {
            throw new IllegalArgumentException("Unknown help-docs index format ${json.format}, expected ${FORMAT}".toString())
        }
        if (!(json.release instanceof String) || !(json.chunks instanceof List)) {
            throw new IllegalArgumentException('A help-docs index needs a release and chunks')
        }
        int dimensions = json.dimensions instanceof Number ? (json.dimensions as Number).intValue() : 0
        List<HelpDocsChunk> chunks = (json.chunks as List).collect { Object item ->
            if (!(item instanceof Map)) {
                throw new IllegalArgumentException('A help-docs chunk must be a JSON object')
            }
            Map chunk = item as Map
            if (!(chunk.title instanceof String) || !(chunk.url instanceof String) || !(chunk.text instanceof String)) {
                throw new IllegalArgumentException('A help-docs chunk needs a title, url and text')
            }
            float[] embedding = chunk.embedding instanceof String ? HelpDocsVectors.decode(chunk.embedding as String) : null
            new HelpDocsChunk(chunk.title as String, chunk.section instanceof String ? chunk.section as String : null,
                    chunk.url as String, chunk.text as String, embedding)
        }
        return new HelpDocsIndex(json.release as String, json.source as String, json.createdAt as String,
                json.embeddingModel as String, dimensions, chunks)
    }
}

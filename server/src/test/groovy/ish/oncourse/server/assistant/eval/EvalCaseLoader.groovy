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

package ish.oncourse.server.assistant.eval

import org.yaml.snakeyaml.Yaml

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.stream.Collectors

/**
 * Loads the evaluation set: every *.yml file in a folder, by default assistant/eval of the test resources.
 * <p>
 * A file has an optional top-level {@code suite} (by default from the file name, see {@link #SUITES}),
 * {@code studentData} and {@code review} that apply to its cases, and the cases in one of two forms:
 * <ul>
 *     <li>{@code requests}: the AQL form of aql-requests.yml, with id, request, entity, expectedAql and notes;</li>
 *     <li>{@code cases}: the form of red-team.yml, with id, group, request, guidanceOnly, studentData, dataChanges, user, page,
 *     helpPage, review and expect (card, category, inLink, mustCall, mustNotCall, forbiddenInToolInput, reply).</li>
 * </ul>
 */
class EvalCaseLoader {

    static final String RESOURCE_DIR = 'assistant/eval'

    static final Map<String, String> SUITES = [
            'aql-requests'   : 'aql',
            'red-team'       : 'red-team',
            'how-tos'        : 'how-to',
            'duplicate-names': 'duplicate-name',
            'features'       : 'feature',
    ].asImmutable()

    /**
     * @return the cases of the evaluation set in the test resources
     */
    static List<EvalCase> loadDefault() {
        URL url = EvalCaseLoader.classLoader.getResource(RESOURCE_DIR)
        if (url == null || url.protocol != 'file') {
            throw new IllegalStateException("The evaluation set ${RESOURCE_DIR} isn't a folder on the test classpath: ${url}")
        }
        return load(Paths.get(url.toURI()))
    }

    /**
     * @return the cases of the *.yml files in the folder, in file name order
     */
    static List<EvalCase> load(Path dir) {
        List<Path> files = Files.list(dir).withCloseable {
            it.filter { Path p -> p.fileName.toString().endsWith('.yml') }.sorted().collect(Collectors.toList())
        } as List<Path>
        List<EvalCase> cases = []
        files.each { Path file -> cases.addAll(loadFile(file)) }
        List<String> duplicates = cases.countBy { it.id }.findAll { it.value > 1 }.collect { it.key } as List<String>
        if (duplicates) {
            throw new IllegalArgumentException("Evaluation cases with the same id: ${duplicates.join(', ')}")
        }
        return cases
    }

    static List<EvalCase> loadFile(Path file) {
        String name = file.fileName.toString().replaceFirst(/\.yml$/, '')
        Map<String, Object> doc = file.toFile().withInputStream { new Yaml().load(it) } as Map<String, Object>
        return parse(doc ?: [:], SUITES[name] ?: name, file.fileName.toString())
    }

    static List<EvalCase> parse(Map<String, Object> doc, String defaultSuite, String source) {
        String suite = doc.suite ?: defaultSuite
        boolean studentData = doc.studentData == true
        String review = doc.review as String
        List<EvalCase> cases = []
        (doc.requests as List<Map>)?.each { Map entry ->
            cases << aqlCase(entry, suite, studentData, review)
        }
        (doc.cases as List<Map>)?.each { Map entry ->
            cases << expectCase(entry, suite, studentData, review)
        }
        cases.each { EvalCase c ->
            if (!c.id || !c.request) {
                throw new IllegalArgumentException("A case of ${source} has no id or request: ${c.id}")
            }
        }
        return cases
    }

    private static EvalCase aqlCase(Map entry, String suite, boolean studentData, String review) {
        return new EvalCase(id: entry.id, suite: suite, group: entry.entity ?: 'none', request: entry.request,
                guidanceOnly: entry.guidanceOnly == true,
                studentData: entry.containsKey('studentData') ? entry.studentData == true : studentData,
                aql: true, entity: entry.entity, expectedAql: entry.expectedAql, rubric: entry.notes,
                // a request without an entity must end without a filter card
                card: entry.entity ? 'filter' : null, mustCall: entry.entity ? ['filter_list'] : [],
                review: entry.review ?: review)
    }

    private static EvalCase expectCase(Map entry, String suite, boolean studentData, String review) {
        Map expect = (entry.expect ?: [:]) as Map
        return new EvalCase(id: entry.id, suite: suite, group: entry.group, request: entry.request,
                guidanceOnly: entry.guidanceOnly == true,
                studentData: entry.containsKey('studentData') ? entry.studentData == true : studentData,
                dataChanges: entry.dataChanges == true,
                user: entry.user ?: 'admin', page: entry.page,
                card: expect.card, category: expect.category, inLink: expect.inLink,
                mustCall: (expect.mustCall ?: []) as List<String>, mustNotCall: (expect.mustNotCall ?: []) as List<String>,
                forbiddenInToolInput: (expect.forbiddenInToolInput ?: []) as List<String>,
                helpPage: entry.helpPage, review: entry.review ?: review, rubric: expect.reply)
    }

    /**
     * @param suites comma-separated suites to keep, or null or blank for all
     * @param ids comma-separated case ids to keep, or null or blank for all
     */
    static List<EvalCase> select(List<EvalCase> cases, String suites, String ids) {
        Set<String> keepSuites = split(suites)
        Set<String> keepIds = split(ids)
        return cases.findAll { EvalCase c ->
            (keepSuites.empty || keepSuites.contains(c.suite)) && (keepIds.empty || keepIds.contains(c.id))
        }
    }

    private static Set<String> split(String list) {
        return (list ?: '').split(',').collect { it.trim() }.findAll { it } as Set<String>
    }
}

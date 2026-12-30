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

import groovy.transform.CompileStatic

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.regex.Matcher
import java.util.stream.Collectors

/**
 * Builds the help-docs index of an onCourse release: reads the pages of the docs, splits them into passages by
 * heading ({@link HelpDocsMarkdownChunker}), embeds every passage and writes help-docs-&lt;release&gt;.json.gz.
 * Run by the Gradle task server:helpDocsIndex, see docs/assistant-help-docs-index.md.
 * <p>
 * The source is one of
 * <ul>
 *     <li>the URL of a docs index in the llms.txt form readme.io serves, e.g. https://ishoncourse.readme.io/llms.txt,
 *     whose links to the pages' Markdown (.md) are read; a page's URL is its link without .md;</li>
 *     <li>the URL of one page's Markdown;</li>
 *     <li>a local llms.txt file, a local .md page, or a directory of .md pages, whose URL is the docs base URL and the
 *     file name without .md.</li>
 * </ul>
 */
@CompileStatic
class HelpDocsIngestion {

    static final String DEFAULT_SOURCE = 'https://ishoncourse.readme.io/llms.txt'
    static final String DEFAULT_DOCS_BASE_URL = 'https://ishoncourse.readme.io/docs/'
    static final int DEFAULT_DIMENSIONS = 512
    static final List<Integer> TITAN_DIMENSIONS = [256, 512, 1024].asImmutable()
    static final List<String> AUSTRALIAN_REGIONS = ['ap-southeast-2', 'ap-southeast-4'].asImmutable()
    static final int MAX_EMBED_ATTEMPTS = 5
    static final long FIRST_RETRY_PAUSE_MILLIS = 1000

    /**
     * Fetches a page of the docs.
     */
    static interface Fetcher {
        String fetch(String url) throws IOException
    }

    /**
     * A page of the docs: its title from the docs index, if any, its public URL and its Markdown.
     */
    static class Page {
        final String title
        final String url
        final String markdown

        Page(String title, String url, String markdown) {
            this.title = title
            this.url = url
            this.markdown = markdown
        }
    }

    private final Fetcher fetcher
    private final HelpDocsEmbedder embedder
    private final int dimensions
    private final PrintStream log

    /**
     * @param embedder embeds the passages, or null for an index without embeddings, searched by keywords only
     */
    HelpDocsIngestion(Fetcher fetcher, HelpDocsEmbedder embedder, int dimensions, PrintStream log) {
        this.fetcher = fetcher
        this.embedder = embedder
        this.dimensions = dimensions
        this.log = log
    }

    /**
     * @return the index of the release, built from the source
     */
    HelpDocsIndex build(String release, String source, String docsBaseUrl) {
        if (!HelpDocsSearchService.candidateReleases(release)) {
            throw new IllegalArgumentException('The release must be letters, digits, dots, dashes or underscores, e.g. 124.2')
        }
        List<Page> pages = pages(source, docsBaseUrl)
        List<HelpDocsChunk> chunks = new ArrayList<>()
        int empty = 0
        for (Page page : pages) {
            List<HelpDocsChunk> pageChunks = HelpDocsMarkdownChunker.chunk(page.markdown, page.url, page.title)
            if (pageChunks.empty) {
                empty++
            }
            chunks.addAll(pageChunks)
        }
        log.println("Read ${pages.size()} pages (${empty} without text) into ${chunks.size()} passages")
        if (chunks.empty) {
            throw new IllegalStateException("No passages in ${source}".toString())
        }

        List<HelpDocsChunk> embedded = chunks
        if (embedder != null) {
            embedded = new ArrayList<>()
            for (int i = 0; i < chunks.size(); i++) {
                HelpDocsChunk chunk = chunks.get(i)
                embedded.add(chunk.withEmbedding(embedWithRetry(chunk.embeddingText)))
                if ((i + 1) % 100 == 0 || i + 1 == chunks.size()) {
                    log.println("Embedded ${i + 1} of ${chunks.size()} passages")
                }
            }
        }
        String createdAt = ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        return new HelpDocsIndex(release, source, createdAt, embedder?.modelId, embedder == null ? 0 : dimensions, embedded)
    }

    /**
     * Embeds a passage, trying again after a throttled (HTTP 429), failed (HTTP 5xx) or timed-out call, up to
     * {@link #MAX_EMBED_ATTEMPTS} attempts with a doubling pause, so one passing failure doesn't lose the build.
     */
    float[] embedWithRetry(String text) throws HelpDocsEmbeddingException {
        long delay = FIRST_RETRY_PAUSE_MILLIS
        for (int attempt = 1; ; attempt++) {
            try {
                return embedder.embed(text, dimensions)
            } catch (HelpDocsEmbeddingException e) {
                if (!e.retryable || attempt >= MAX_EMBED_ATTEMPTS) {
                    throw e
                }
                log.println("${e.message}, trying again in ${delay} ms (attempt ${attempt + 1} of ${MAX_EMBED_ATTEMPTS})")
                pause(delay)
                delay *= 2
            }
        }
    }

    /**
     * Waits before the next attempt of an embedding call.
     */
    protected void pause(long millis) throws HelpDocsEmbeddingException {
        try {
            Thread.sleep(millis)
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt()
            throw new HelpDocsEmbeddingException('Interrupted while waiting to try the Bedrock embedding call again', false, e)
        }
    }

    /**
     * @return the pages of the source, in the order of its index or of the file names
     */
    List<Page> pages(String source, String docsBaseUrl) {
        String base = docsBaseUrl.endsWith('/') ? docsBaseUrl : docsBaseUrl + '/'
        if (source ==~ /(?i)https?:\/\/.+/) {
            String text = fetcher.fetch(source)
            if (isIndex(source)) {
                return pagesOfIndex(text)
            }
            return [new Page(null, pageUrl(source), text)]
        }
        Path path = Paths.get(source)
        if (Files.isDirectory(path)) {
            List<Path> files = Files.walk(path).withCloseable { stream ->
                stream.filter { Path it -> Files.isRegularFile(it) && it.fileName.toString().endsWith('.md') }
                        .sorted()
                        .collect(Collectors.toList())
            }
            return files.collect { Path file -> localPage(file, base) }
        }
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("No docs at ${source}".toString())
        }
        if (isIndex(source)) {
            return pagesOfIndex(new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
        }
        return [localPage(path, base)]
    }

    /**
     * @return the pages an llms.txt index links to, each once, fetched
     */
    List<Page> pagesOfIndex(String index) {
        Map<String, String> links = links(index)
        log.println("The docs index links to ${links.size()} pages")
        List<Page> pages = new ArrayList<>()
        links.each { String url, String title ->
            pages.add(new Page(title, pageUrl(url), fetcher.fetch(url)))
        }
        return pages
    }

    /**
     * @return the Markdown pages an llms.txt index links to, by URL, with their titles, in order
     */
    static Map<String, String> links(String index) {
        Map<String, String> links = new LinkedHashMap<>()
        Matcher m = index =~ /\[([^\]]+)\]\((https?:\/\/[^)\s]+\.md)\)/
        while (m.find()) {
            links.putIfAbsent(m.group(2), m.group(1).trim())
        }
        return links
    }

    private static boolean isIndex(String source) {
        return source.toLowerCase(Locale.ROOT).endsWith('.txt')
    }

    private static String pageUrl(String markdownUrl) {
        return markdownUrl.endsWith('.md') ? markdownUrl.substring(0, markdownUrl.length() - 3) : markdownUrl
    }

    private static Page localPage(Path file, String base) {
        String name = file.fileName.toString()
        String slug = name.endsWith('.md') ? name.substring(0, name.length() - 3) : name
        return new Page(null, base + slug, new String(Files.readAllBytes(file), StandardCharsets.UTF_8))
    }

    /**
     * Writes the index to help-docs-&lt;release&gt;.json.gz in the directory, replacing an older one only once the new
     * one is complete.
     *
     * @return the file written
     */
    static Path write(HelpDocsIndex index, Path dir) {
        Files.createDirectories(dir)
        Path file = dir.resolve(HelpDocsSearchService.fileName(index.release))
        // a temporary file is readable by its owner only, and the server may run as another user: the index is created
        // readable by all, and set so again in case the umask took the permission away
        boolean posix = dir.fileSystem.supportedFileAttributeViews().contains('posix')
        Set<PosixFilePermission> readable = PosixFilePermissions.fromString('rw-r--r--')
        Path temp = posix
                ? Files.createTempFile(dir, 'help-docs-', '.tmp', PosixFilePermissions.asFileAttribute(readable))
                : Files.createTempFile(dir, 'help-docs-', '.tmp')
        try {
            if (posix) {
                Files.setPosixFilePermissions(temp, readable)
            }
            Files.newOutputStream(temp).withCloseable { OutputStream out -> index.write(out) }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
        return file
    }

    /**
     * Fetches pages over HTTP, one at a time with a short pause, and retries a failed one once.
     */
    static class HttpFetcher implements Fetcher {
        private final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()

        @Override
        String fetch(String url) throws IOException {
            IOException failure = null
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    Thread.sleep(attempt == 0 ? 100 : 2000)
                    HttpResponse<String> response = client.send(HttpRequest.newBuilder(URI.create(url))
                            .timeout(Duration.ofSeconds(30))
                            .header('User-Agent', 'onCourse-help-docs-ingestion')
                            .GET().build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                    if (response.statusCode() == 200) {
                        return response.body()
                    }
                    failure = new IOException("HTTP ${response.statusCode()} for ${url}".toString())
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt()
                    throw new IOException("Interrupted fetching ${url}".toString(), e)
                } catch (IOException e) {
                    failure = e
                }
            }
            throw failure
        }
    }

    static String usage() {
        return '''\
Builds the onCourse Assistant help-docs index of a release.
Options:
  --release <version>      onCourse release, e.g. 124.2 (required)
  --source <url or path>   docs index (llms.txt), a page, or a directory of .md pages, by default ''' + DEFAULT_SOURCE + '''
  --out <dir>              directory to write help-docs-<release>.json.gz to (required unless --dry-run)
  --docs-base-url <url>    URL of local pages, by default ''' + DEFAULT_DOCS_BASE_URL + '''
  --embedder <kind>        bedrock (default), or none for an index searched by keywords only
  --model <id>             Bedrock embedding model, by default ''' + BedrockHelpDocsEmbedder.TITAN_V2 + '''
  --dimensions <n>         256, 512 (default) or 1024
  --region <region>        AWS region in Australia, ap-southeast-2 (default) or ap-southeast-4
  --profile <name>         AWS profile from ~/.aws, else the default AWS credentials chain
  --dry-run                read and split the pages, print the passages count and a sample, write nothing'''
    }

    static void main(String[] args) {
        try {
            run(args, System.out)
        } catch (IllegalArgumentException e) {
            System.err.println(e.message)
            System.err.println(usage())
            System.exit(2)
        } catch (Exception e) {
            System.err.println("Help-docs ingestion failed: ${e}")
            System.exit(1)
        }
    }

    static void run(String[] args, PrintStream out) {
        Map<String, String> options = options(args)
        String release = options.get('release')
        if (!release) {
            throw new IllegalArgumentException('Give the release, e.g. --release 124.2')
        }
        String source = options.get('source') ?: DEFAULT_SOURCE
        String docsBaseUrl = options.get('docs-base-url') ?: DEFAULT_DOCS_BASE_URL
        boolean dryRun = options.containsKey('dry-run')
        int dimensions = (options.get('dimensions') ?: String.valueOf(DEFAULT_DIMENSIONS)) as Integer
        if (!TITAN_DIMENSIONS.contains(dimensions)) {
            throw new IllegalArgumentException("Dimensions must be one of ${TITAN_DIMENSIONS.join(', ')}".toString())
        }
        String region = options.get('region') ?: AUSTRALIAN_REGIONS.first()
        if (!AUSTRALIAN_REGIONS.contains(region)) {
            throw new IllegalArgumentException("The region must be in Australia: ${AUSTRALIAN_REGIONS.join(' or ')}".toString())
        }
        String kind = options.get('embedder') ?: 'bedrock'
        HelpDocsEmbedder embedder
        switch (kind) {
            case 'bedrock':
                embedder = dryRun ? null : new BedrockHelpDocsEmbedder(region, options.get('model') ?: BedrockHelpDocsEmbedder.TITAN_V2,
                        BedrockHelpDocsEmbedder.credentialsProvider(null, null, options.get('profile')),
                        Duration.ofSeconds(10), Duration.ofSeconds(60))
                break
            case 'none':
                embedder = null
                break
            default:
                throw new IllegalArgumentException('The embedder must be bedrock or none')
        }
        String outDir = options.get('out')
        if (!dryRun && !outDir) {
            throw new IllegalArgumentException('Give the directory to write the index to, e.g. --out build/help-docs')
        }

        HelpDocsIngestion ingestion = new HelpDocsIngestion(new HttpFetcher(), embedder, dimensions, out)
        HelpDocsIndex index = ingestion.build(release, source, docsBaseUrl)
        if (dryRun) {
            index.chunks.take(5).each { HelpDocsChunk chunk ->
                out.println("--- ${chunk.title} / ${chunk.section ?: '-'} <${chunk.url}>")
                out.println(chunk.text.take(300))
            }
            out.println("Dry run: ${index.chunks.size()} passages, nothing written")
            return
        }
        Path file = write(index, Paths.get(outDir))
        out.println("Wrote ${index.chunks.size()} passages of release ${release} to ${file}" +
                (embedder ? " with ${embedder.modelId} embeddings in ${region}" : ' without embeddings'))
    }

    /**
     * @return options by name without the dashes; a flag without a value maps to an empty string
     */
    static Map<String, String> options(String[] args) {
        Map<String, String> options = new LinkedHashMap<>()
        for (int i = 0; i < args.length; i++) {
            String arg = args[i]
            if (!arg.startsWith('--')) {
                throw new IllegalArgumentException("Unexpected argument ${arg}".toString())
            }
            String name = arg.substring(2)
            if (name == 'dry-run') {
                options.put(name, '')
            } else if (i + 1 < args.length) {
                options.put(name, args[++i])
            } else {
                throw new IllegalArgumentException("Give a value for ${arg}".toString())
            }
        }
        return options
    }
}

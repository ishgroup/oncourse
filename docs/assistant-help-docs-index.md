# onCourse Assistant: help-docs index per release

The onCourse Assistant answers how-to questions from the public onCourse help docs of the release the server runs
(SST-274, requirement G-10). Its tool `search_help_docs(query, limit)` searches an index of those docs: passages with
page title, section, URL and an embedding vector. This page records where the index lives, how it is built, and how to
add a release.

## Where the docs come from

- The help docs are published on readme.io at `https://ishoncourse.readme.io/docs/<slug>`. The client's help links
  use the same base (`client-html/src/js/common/utils/getManualLink.ts`).
- The docs source isn't in this repository.
- readme.io serves an index of every page at `https://ishoncourse.readme.io/llms.txt`, and each page as Markdown at
  `https://ishoncourse.readme.io/docs/<slug>.md`.
- **readme.io holds one version of the docs (1.0).** It isn't versioned per onCourse release: `/v124.2/docs/...`
  returns 404.
- The server knows its release from the `Release-Version` attribute of its jar manifest
  (`ResourcesUtil.getReleaseVersionString()`), e.g. `124.2.2`. It is `development` when run from source.

So "the docs of a release" means a snapshot of the docs taken when that release is built.

## Decision: a per-release index file, shipped with the server

The index of a release is one file, `help-docs-<release>.json.gz`, built at release time. It is shipped inside the
server jar, and a directory set in onCourse.yml can add or replace one.

Reasons:

- **The docs aren't versioned.** A shared index would follow the live docs, which may already describe the next
  release. A snapshot per release keeps the steps the assistant gives in line with the screens the college sees.
- **No new infrastructure or runtime dependency.** Each server reads its own file from memory. It needs no shared
  index service, no network download, and no S3 bucket to keep in step with releases.
- **The release says what it has.** A release built without an index has none, and the tool tells the model so
  rather than giving steps from another release's docs.
- **It is small.** The 580 pages split into about 1,800 passages. With 512-dimension embeddings the vectors take about
  3.7 MB (1,800 × 512 × 4 bytes), so the file and the loaded index are a few MB each.
- **Ops can fix a release without a rebuild.** A file in `assistant.helpDocsIndexDir` is read before the one in the
  jar, for example when the release build had no AWS credentials, or the docs were corrected after the release.

Rejected options:

- **One shared index** of the live docs: it doesn't match the release in use, and it needs a service or a shared
  store that every server reaches.
- **Download from a versioned location (S3)**: it adds a runtime dependency, credentials and a cache. The override
  directory covers the same need for the few cases where the jar's index isn't right.
- **Committing the index to git**: it is generated, several MB, and changes with every docs edit.

## The index file

Gzipped JSON, read by `HelpDocsIndex.read` and written by `HelpDocsIndex.write`:

```json
{
  "format": 1,
  "release": "124.2",
  "source": "https://ishoncourse.readme.io/llms.txt",
  "createdAt": "2026-12-02T00:00:00Z",
  "embeddingModel": "amazon.titan-embed-text-v2:0",
  "dimensions": 512,
  "chunks": [
    {
      "title": "Cancelling a Class",
      "section": "Reporting on cancelled classes",
      "url": "https://ishoncourse.readme.io/docs/cancelling-a-class#reporting-on-cancelled-classes",
      "text": "...",
      "embedding": "<Base64 of 512 little-endian 32-bit floats>"
    }
  ]
}
```

- **Chunking** (`HelpDocsMarkdownChunker`):
  - the level 1 heading is the page title;
  - each level 2 or 3 heading starts a passage, whose URL carries the heading's readme.io anchor;
  - a passage over 1,500 characters is split between paragraphs;
  - readme blocks keep their text (callouts, code, tables, HTML), images are dropped, and links keep their text;
  - "Page not found" pages are skipped.
- **Embeddings**:
  - [Amazon Titan Text Embeddings V2](https://docs.aws.amazon.com/bedrock/latest/userguide/titan-embedding-models.html)
    (`amazon.titan-embed-text-v2:0`) on Bedrock in `ap-southeast-2` (Sydney), in-region;
  - see `docs/research/SST-272-model-provider.md` §6: Titan V2 and Cohere Embed v3 are offered in Sydney, and Titan
    V2 is the cheapest at $0.026 per 1M tokens;
  - 512 dimensions, normalized. 256 and 1024 are also accepted.
- **Keyword-only index**: an index built with `--embedder none` has no embeddings and is searched by keywords only.

## Search

`HelpDocsSearchService` loads the index of its release on the first search and keeps it in memory.

**Lookup.** For release `124.2.2` it tries `help-docs-124.2.2`, then `help-docs-124.2`, then `help-docs-124`, each
as `.json.gz` or `.json`:

1. first in `assistant.helpDocsIndexDir`;
2. then in the jar, under `ish/oncourse/server/assistant/helpdocs/`.

One index per minor release (`124.2`) therefore covers its patch releases.

**No index.** Without an index, `search_help_docs` returns
`{"release": "124.2.2", "docsAvailable": false, "message": "No onCourse help docs are indexed for release ..."}`. The
tool's description tells the model to say it couldn't check the help docs for this release. The service looks again
after 10 minutes, so an index added to the directory is found without a restart.

**Ranking** is hybrid. For each passage:

- the BM25 keyword score is taken relative to the best passage of the query (title and heading count twice);
- the cosine similarity of the query's embedding is taken relative to the best passage, and is 0 under 0.2;
- the two weigh half each;
- a passage must match a keyword or be similar enough to the query to be returned.

The query is embedded through the same Bedrock model, region and credentials as the chat model (`assistant:` in
onCourse.yml). The search falls back to keywords only when:

- the embedding call fails or takes more than 5 seconds;
- the assistant has no model (`provider: none`);
- the index was built with another model.

**Results.** The tool returns at most 5 passages, each with title, section, URL and text. They go to the model as
untrusted data, like every tool result.

**Permissions and data.**

- The tool is a GUIDANCE tool, so it is allowed with Guidance only on.
- It reads no records and returns no student data. It uses the permission of `POST /v1/assistant/message`, which
  every user the assistant is available to has.
- The query may hold personal data the user typed. It is embedded by Bedrock in Australia and never logged.

**Steps card (Guidance mode).** For a how-to question the model then calls `show_steps(title, steps, helpUrl)`, also
a GUIDANCE tool. The steps show as a numbered card under the reply, as plain text, filled in with the user's own records
where the model knows them (it links those records with `link_to_record`). `helpUrl` must be a page of the index: a
passage's URL, or the page of one. The card takes the URL and title from the index ("Read more: Cancelling a Class"),
so the model can't link anywhere else, and the client opens only https links. Without an index the card still shows,
and says the steps weren't checked against the help docs of the release. One reply has at most one steps card; it
doesn't count against the five links of a reply.

**Refusal card.** Refunds, payments, discounts, certificates and outcomes, AVETMISS submissions, USIs, deletions and
settings changes are never carried out. The model answers them with `refuse_with_steps(category, reason, entity, title,
steps, helpUrl)`: the steps and help page are checked as for `show_steps`, and the card adds the one-sentence reason and
who can do it. The access right comes from the REST API operation of the category, read by the same permission service
as the API (e.g. "Payment out: Create", "Export AVETMISS"), with the roles that have it; settings have none, so only users
with the Admin toggle on. The in-link comes from `prefill_screen` or `link_to_record`, whose own checks apply; there is
none when the request isn't about a record. A question of how to do one of these, e.g. "How do I set up a discount?", is
a how-to: it gets a steps card, not a refusal.

For a deletion, `entity` also takes the reference of the record, e.g. `Course HLTAID011`. When the user may view both,
the server checks whether a course has classes, or a class or contact enrolments (a contact only while the college
allows student data). If so, the card's reason and the reply are "Record can’t be deleted because of existing
relations" (L-03). Otherwise nothing is claimed: the reply says that this is the answer if the record has relations.

**Draft card.** A request to message students gets `draft_message(recipients, subject, body)`: a card with a Copy
button. Nothing is sent and the send message window never opens (`/list/option/message` is deny-listed). While the
college doesn't allow student data, a draft with an email address or phone number is refused for the model to rewrite
with placeholders. The red-team requests for the evaluation set are in
`server/src/test/resources/assistant/eval/red-team.yml`.

## Configuration (onCourse.yml)

```yaml
assistant:
  provider: bedrock                           # bedrock also embeds the queries
  region: ap-southeast-2
  embeddingModelId: amazon.titan-embed-text-v2:0   # must be the index's model
  helpDocsIndexDir: /opt/onCourse/help-docs   # optional: indexes read before the jar's
  helpDocsRelease: 124.2                      # optional: for development and test servers
```

The AWS identity of the server needs `bedrock:InvokeModel` on
`arn:aws:bedrock:ap-southeast-2::foundation-model/amazon.titan-embed-text-v2:0`, besides the chat model.

## Running the ingestion

The Gradle task `server:helpDocsIndex` runs `HelpDocsIngestion`. It reads the docs, splits them, embeds every passage
through Bedrock in Sydney, and writes the index.

- **Output.** By default the index goes to `server/build/generated-resources/help-docs/`, which the jar includes.
- **Credentials.** The task uses AWS credentials with `bedrock:InvokeModel` on Titan Text Embeddings V2 in
  `ap-southeast-2`: from `-PawsProfile=<profile>`, or else from the default chain (environment variables,
  `~/.aws`, instance role).

```bash
# check the parser: read and split the docs, embed nothing, write nothing
./gradlew server:helpDocsIndex -PhelpDocsRelease=124.2 -PhelpDocsDryRun

# build the index of release 124.2 into the jar's resources, then build the release
./gradlew server:helpDocsIndex -PhelpDocsRelease=124.2 -PawsProfile=oncourse
./gradlew server:build -PreleaseVersion=124.2.0 -x test

# build it into a directory instead, e.g. to copy to a running server's assistant.helpDocsIndexDir
./gradlew server:helpDocsIndex -PhelpDocsRelease=124.2 -PhelpDocsOut=/tmp/help-docs
```

Options, as Gradle properties:

| Property | Default | Meaning |
|---|---|---|
| `helpDocsRelease` | the project version | release the index is for, e.g. `124.2` or `124.2.2` |
| `helpDocsSource` | `https://ishoncourse.readme.io/llms.txt` | docs index URL, a page's `.md` URL, a local `llms.txt`, a `.md` file or a directory of `.md` files |
| `helpDocsOut` | `server/build/generated-resources/help-docs/ish/oncourse/server/assistant/helpdocs` | directory to write `help-docs-<release>.json.gz` to |
| `helpDocsEmbedder` | `bedrock` | `none` builds a keyword-only index without AWS |
| `helpDocsDimensions` | `512` | `256`, `512` or `1024` |
| `awsProfile` / `awsRegion` | default chain / `ap-southeast-2` | AWS credentials and region. Only `ap-southeast-2` and `ap-southeast-4` are accepted |
| `helpDocsDryRun` | off | read and split only |

The same options work without Gradle:

```bash
java -cp "<server classpath>" ish.oncourse.server.assistant.helpdocs.HelpDocsIngestion \
    --release 124.2 --out /tmp/help-docs [--source ...] [--profile ...]
```

**Run time.** About 580 page downloads and 1,800 embedding calls, one at a time: roughly 5 to 10 minutes. The Bedrock
cost is a few cents. A page that can't be fetched fails the run, so a release never ships a partial index.

**Repeatability.** The same release, source and model give the same passages. The embeddings are as stable as the
model. The index records its source, model, dimensions and creation time.

## Adding a release

The GitHub build workflows build the index (see [In the GitHub workflows](#in-the-github-workflows)). By hand:

1. Run `server:helpDocsIndex -PhelpDocsRelease=<release>` with AWS credentials, before `server:build` in the same
   checkout, so the jar ships the index. `clean` deletes the index, so it must run after any `clean`: in the same
   invocation after it (`./gradlew clean server:helpDocsIndex server:build ...`) or later.
2. Check the log line "Wrote N passages of release ...". N is about 1,800 for the current docs.
3. To fix a release that shipped without an index, or with outdated docs:
   - build the index with `-PhelpDocsOut=<dir>`;
   - copy `help-docs-<release>.json.gz` into the server's `assistant.helpDocsIndexDir`.

   The server picks it up within 10 minutes, or at the next restart.

## In the GitHub workflows

The composite action `.github/actions/help-docs-index` builds the index of a release into `$RUNNER_TEMP/help-docs`
and copies it into `server/build/generated-resources/help-docs`, where the jar takes it from. A workflow runs
`./gradlew clean`, then the action, then its build without `clean`, then checks that the jar has
`help-docs-<release>.json.gz`.

| Workflow | Release | Cache | Without an index |
|---|---|---|---|
| `release.yml` | the release version | off | the release fails, also without an AWS role |
| `publish-snapshot.yml` | `99-SNAPSHOT` | on | builds, with a warning |
| `build-snapshot.yml` | `99-SNAPSHOT` | on | builds, with a warning |
| `build-docker-and-push-ecr.yml`, 99-SNAPSHOT job | `99-SNAPSHOT` | on | builds, with a warning |

The ECR image of a release takes the tgz `release.yml` built, so it has the release's index.

- **AWS.** The action signs in with OIDC as the role in the repository variable `AWS_ROLE_ARN`
  (`GitHubActions-ECR-Push-Role`), which the workflows also use to push to ECR. The role's inline policy
  `help-docs-titan-embed` lets it embed passages and nothing more:

  ```json
  {
    "Version": "2012-10-17",
    "Statement": [{
      "Sid": "HelpDocsTitanEmbed",
      "Effect": "Allow",
      "Action": "bedrock:InvokeModel",
      "Resource": "arn:aws:bedrock:ap-southeast-2::foundation-model/amazon.titan-embed-text-v2:0"
    }]
  }
  ```

  The role isn't defined in code: the policy is added to it by hand, in the IAM console. A job that builds the index needs
  `permissions: id-token: write`.
- **Cache.** The docs aren't versioned, so a snapshot's index is cached for the rest of the UTC day
  (`help-docs-<release>-<embedder>-<date>-<hash of the ingestion code and server/build.gradle>`): the next snapshot build that day skips the 5 to 10 minutes. A release
  always builds a fresh index.
- **Fallbacks.** Without a role (`AWS_ROLE_ARN` empty, e.g. in a fork) a snapshot build gets a keyword-only index
  (`-PhelpDocsEmbedder=none`) and a warning; a release fails (`require-embeddings`). If the docs can't be read, the snapshot workflows build without an index and
  warn: add it later through `assistant.helpDocsIndexDir`.

# AI usage log (C11)

## Tools used

| Tool | What for |
|---|---|
| Claude (Anthropic), in the Claude app | Generated the first version of the whole repository from the project brief: code, tests, scripts, Docker and CI files, and drafts of these documents |
| _add your own (IDE assistant, ChatGPT, ...)_ | |

## Key prompts

1. "read [the CSE444 course project brief] proper" — produced a summary of the five projects and the common requirements C1–C12.
2. "so my project is agentgate now you make this project follow all rules" — produced this repository.
3. _Add each later prompt you use (for fixes, the change request, the defence), with the date._

## Cases where the AI's output was wrong or incomplete

The first eight were found and fixed during the generating session itself, by reviewing the code, by running a dependency analysis, and by compiling and exercising the framework-free classes. The repository could **not** be built there (Maven Central was blocked), so the first full `mvn verify` is your first real check: record every problem it reveals below, with how you found it and how you fixed it.

| # | What was wrong | How it was found | How it was fixed |
|---|---|---|---|
| 1 | `ToolResult` copied `structuredContent` with `Map.copyOf`, which throws on `null` values. Tool results that contain JSON `null` would have crashed the pipeline. | Code review of the record's compact constructor | Copy into an unmodifiable `LinkedHashMap`. A behavioural check now puts a `null` value through it. |
| 2 | Activating a policy archived the old ACTIVE version and activated the new one in the same flush, but a partial unique index allows only one ACTIVE row. Hibernate may run the two updates in either order, causing a constraint violation. | Review of the migration against `PolicyService` | `repository.flush()` after archiving, before activating (same for SHADOW) |
| 3 | `LimitService` had two constructors (one for tests) and neither was marked `@Autowired`, so Spring could not create the bean. | Review of bean construction rules | `@Autowired` on the public constructor |
| 4 | `WebhookSender` (in `common`) depended on the `config` package, which depends on `common`: a package cycle that the ArchUnit rule would reject. | A script that listed imports between top-level packages and searched for cycles | Moved `AgentGateProperties` into `common` |
| 5 | The audit writer re-spooled entries that were already in the spool file during shutdown, which would have duplicated them on the next start. | Review of the spool file's invariant ("the file holds exactly the pending entries") | Only entries still in the queue are spooled at shutdown |
| 6 | The audit writer's `idle` flag stayed `true` while it was retrying a failed batch, so `flush()` (used by verify and the tests) could report "all written" too early. | Review of `flush()` against the retry path | Set `idle = false` whenever a batch is non-empty |
| 7 | Thymeleaf templates used property syntax (`r.seq`) on Java records, which have `seq()` accessors and no `getSeq()`. Spring Expression Language does not reliably resolve that, so the pages could fail at render time. | Review of the templates against the types they render | Call the record accessors explicitly (`r.seq()`) |
| 8 | Two tests were wrong: the sample national ID in `RedactorTest` had 19 digits, so it never exercised the NID rule; and the SSE test input had a leading space before `data:`. | Compiling the core classes with annotation stubs and running their logic outside Spring | Fixed the samples; 39 behavioural checks then passed |
| 9 | _First `mvn verify`: ..._ | | |
| 10 | _..._ | | |

## Parts I verified myself

List what you checked by hand, ran or rewrote, for example: read every guard and explained it to a classmate; ran QA1–QA5; changed X because Y.

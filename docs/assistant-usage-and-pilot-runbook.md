# onCourse Assistant: usage, cost attribution and pilot switch-on (runbook)

SST-273 (AI-11). Ops steps for ish. Nothing here changes an instance by itself.

## 1. What onCourse records

- **One usage row per message** the assistant answered, in the `AssistantUsage` table of the college's database (Liquibase `157.upgrade.yml`):
  - time, user, model id;
  - model calls and tool calls;
  - input, output, cache-read and cache-write tokens, summed over every model call of the message, tool loop included;
  - estimated cost in USD.
- A message the model failed on, after it had already used tokens, is recorded with `answered = 0`. Its tokens are billed, so they count in the totals.
- **Feedback** goes in the `AssistantFeedback` table: one row per rated reply, with the user, time, thumbs up/down, an optional comment, and the question and reply text while the user's conversation still had them.
- **Estimated cost** comes from the price table in `onCourse.yml`. The defaults are Bedrock list prices for the `au.` profiles (SST-272, 24 Nov 2026, USD per 1M tokens):

  | Model id | Input | Output | Cache read | Cache write (5 min) |
  |---|---|---|---|---|
  | `au.anthropic.claude-sonnet-5-5` | 2.20 | 11.00 | 0.11 | 2.75 |
  | `au.anthropic.claude-haiku-5-5` | 0.11 | 0.55 | 0.011 | 0.1375 |
  | `au.anthropic.claude-opus-5-5` | 4.40 | 22.00 | 0.22 | 5.50 |

  The AWS bill is the real figure. The estimate excludes GST, AUD conversion and discounts. A model missing from the table has no cost (logged once).

- **Where to see it**
  - Preferences › onCourse Assistant, for admins: this month and last month (replies, active users, tokens, estimated cost, feedback counts) and active users this week.
  - `GET /a/v1/assistant/usage` (admins only): the same, plus weekly active users for the last 8 weeks.
  - `GET /a/v1/assistant/feedback?limit=100` (admins only): the latest feedback with comments, question, reply, user and model.
  - Months and weeks (Monday start) use the college's time zone from its preferences (the server's when it isn't set).
  - Messages whose model has no price are counted in `unpricedReplies`, and Preferences shows "(cost not known for N messages)" next to the cost.

## 2. Per-college cost attribution in ish's AWS account

**Decision.** The SST-272 spike left open how billing per college works (§7.2 question 3). The PO then chose Claude Sonnet 5.5 through the `au.` profile in ish's AWS account (ap-southeast-2). On that basis, each college gets its own **Bedrock application inference profile**, copied from the `au.anthropic.claude-sonnet-5-5` system profile and tagged with **cost allocation tags**. Each instance calls Bedrock through its own profile. AWS documents application inference profiles as the way to track model-invocation cost per tenant. A profile copied from a geographic profile keeps that profile's routing (Sydney and Melbourne only). The usage table in each college's database (section 1) is a second, independent figure per college.

Code side: set `assistant.inferenceProfileArn` in the instance's `onCourse.yml`. `BedrockModelProvider` then sends the ARN as the model id. `modelId` still names the model for the price table.

### 2.1 Create a profile per college (once per instance)

Run in ish's AWS account, region `ap-southeast-2`. Use one name and one tag value per college: a short, stable instance name in lower case, digits and hyphens, at most 40 characters (e.g. `sttrinians`).

The quickest way is the CloudFormation template [assistant-college-profile.cfn.yaml](assistant-college-profile.cfn.yaml). One stack per college creates the profile with its tags and an invoke policy, and attaches the policy to the college's IAM group. The policy is the hardened form from section 2.2: the `au.` profile and its models are allowed only through the college's own profile. Creating the stack needs `CAPABILITY_NAMED_IAM`, because it names the policy:

```bash
aws cloudformation create-stack --region ap-southeast-2 \
  --stack-name oncourse-assistant-sttrinians \
  --template-body file://docs/assistant-college-profile.cfn.yaml \
  --capabilities CAPABILITY_NAMED_IAM \
  --parameters ParameterKey=College,ParameterValue=sttrinians \
               ParameterKey=CollegeGroup,ParameterValue=college.sttrinians-group
```

The stack output `InferenceProfileArn` is the value for section 2.3. Then run the routing check below. Without `CollegeGroup` the stack creates only the tagged profile and no policy: that is how the evaluation profile `oncourse-assistant-eval` is made (see [assistant-evaluation.md](assistant-evaluation.md)). The manual commands:

```bash
ACCOUNT=<ish account id>
COLLEGE=sttrinians            # short, stable instance name

aws bedrock create-inference-profile --region ap-southeast-2 \
  --inference-profile-name "oncourse-assistant-${COLLEGE}" \
  --description "onCourse Assistant for ${COLLEGE}" \
  --model-source copyFrom=arn:aws:bedrock:ap-southeast-2:${ACCOUNT}:inference-profile/au.anthropic.claude-sonnet-5-5 \
  --tags key=oncourse:college,value=${COLLEGE} key=oncourse:app,value=assistant

# note the returned inferenceProfileArn, then check that it routes to Sydney and Melbourne only
aws bedrock get-inference-profile --region ap-southeast-2 \
  --inference-profile-identifier <inferenceProfileArn> \
  --query 'models[].modelArn'
```

The models must list only `ap-southeast-2` and `ap-southeast-4` foundation-model ARNs. If they list anything else, don't use the profile.

The description accepts only letters, digits, `:`, `.` and single spaces, `_` or `-` between them. A comma makes the call fail.

### 2.2 IAM

The instance's credentials (an instance role, or the access key from `onCourse.yml`) need to invoke through the profile. Scope the policy to that college's profile, so one instance can't bill another college's profile:

```json
{
  "Version": "2012-10-17",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": ["bedrock:InvokeModel", "bedrock:InvokeModelWithResponseStream"],
      "Resource": [
        "arn:aws:bedrock:ap-southeast-2:<account>:application-inference-profile/<profile id>",
        "arn:aws:bedrock:ap-southeast-2:<account>:inference-profile/au.anthropic.claude-sonnet-5-5",
        "arn:aws:bedrock:ap-southeast-2::foundation-model/anthropic.claude-sonnet-5-5*",
        "arn:aws:bedrock:ap-southeast-4::foundation-model/anthropic.claude-sonnet-5-5*"
      ]
    }
  ]
}
```

To stop an instance from bypassing its profile, keep the application profile as the only direct target and move the `au.` profile and the foundation models into a second statement with the condition `"Condition": {"ArnEquals": {"bedrock:InferenceProfileArn": "arn:aws:bedrock:ap-southeast-2:<account>:application-inference-profile/<profile id>"}}`. The template in section 2.1 does this. Real calls through a pilot instance's application profile confirm it: in December 2026, with this condition in place, CloudWatch shows its `AWS/Bedrock` `Invocations` with no `InvocationClientErrors` (dimension `ModelId` = the profile id), so Bedrock puts the application profile's ARN in that key, and the fallback policy above isn't needed.

The help-docs search also embeds each question with `amazon.titan-embed-text-v2:0` (`assistant.embeddingModelId`). Titan has no inference profile, so add `bedrock:InvokeModel` on `arn:aws:bedrock:ap-southeast-2::foundation-model/amazon.titan-embed-text-v2:0`. Without it the search falls back to keywords. The template's `HelpDocsQueryEmbeddings` statement does this.

### 2.3 Instance configuration

```yaml
assistant:
  provider: bedrock
  region: ap-southeast-2
  modelId: au.anthropic.claude-sonnet-5-5          # names the model and its price
  inferenceProfileArn: arn:aws:bedrock:ap-southeast-2:<account>:application-inference-profile/<profile id>
  dataChanges: false                               # the default; leave it off in the pilot (section 3)
  # maxRecordsPerChangeSet: 50                     # the default: most records one proposal may change (section 3)
  # optional: prices in USD per 1M tokens, added to the defaults above
  # prices:
  #   au.anthropic.claude-sonnet-5-5: {input: 2.20, output: 11.00, cacheRead: 0.11, cacheWrite: 2.75}
```

The help docs the assistant searches ship in the server jar, built by the GitHub workflows (see [assistant-help-docs-index.md](assistant-help-docs-index.md#in-the-github-workflows)). A server log line `no help-docs index for release ...` means the build had none: copy one into `assistant.helpDocsIndexDir`.

Restart the instance, send one message and check the server log for `onCourse Assistant model ...: stop end_turn`. A `Bedrock call failed: ...` line means the ARN, IAM or region is wrong. The usage row and the Preferences totals should appear at once.

### 2.4 Cost Explorer

1. Billing and Cost Management › Cost allocation tags: activate `oncourse:college` and `oncourse:app`. Activation can take up to 24 hours and applies only to usage after it.
2. Cost Explorer: filter Service = Amazon Bedrock and the Claude Marketplace line items, then group by Tag `oncourse:college`. Save it as a report, e.g. "Assistant cost per college, monthly".
3. Check after the first full day:
   - The tagged cost per college should roughly match that college's estimated cost on Preferences (excluding tax).
   - Untagged Bedrock spend means some caller doesn't use a profile.
   - If the Marketplace line items for Claude don't carry the tag, use the per-instance usage tables for the split until AWS does, and tell the PO.

## 3. Pilot switch-on (Pilot 1: read-only and guidance)

Pilot instances: Sttrinians, Testish and the TAFE, admin users only. For each instance:

1. Do sections 2.1–2.3 for the instance. Make sure the instance runs a build with the SST-273 database upgrade.
2. Preferences › onCourse Assistant, as an admin:
   - **Enable onCourse Assistant**: on.
   - **Available to**: on, users with the Admin toggle on (the pilot restriction, and the default).
   - **Allow student data to be sent to the AI model**: off (default).
   - Preferences › College › **Default server time zone**: the college's own zone, e.g. `Australia/Sydney`. The
     timetable checks take the college's state, and so its public holidays, from it: see section 6.

   **Who can use it (N-10).** With **Available to** on, only users with the Admin toggle on have the assistant,
   whatever their role. Turned off, each role sets it in Security › User roles › Other › **onCourse Assistant**:

   | Level | The user gets |
   |---|---|
   | Hide | No assistant: no **Ask onCourse AI** button, and its API refuses them (403). |
   | View | Lookups, links, guidance and drafts. The AI model isn't offered the tools that propose changes, as with Guidance only, and the user can't confirm or undo a change (403). The filter card doesn't offer **Save as filter**. |
   | Edit | Also proposals of changes on review cards, while `assistant.dataChanges` is on. |

   Users with the Admin toggle on always have Edit. Print, Create and Delete don't apply. The assistant still acts
   only within the user's other access rights. Roles saved before this setting existed have no value for it and get
   **Edit**, what all users had before, so turning **Available to** off still opens the assistant to everyone; lower
   the roles that shouldn't have it first. A new role starts at Hide, like its other rights. A user with several roles
   gets the setting of one of them, as for every other access right. Like every other access right, a role change
   applies as the user's login session picks it up; the check after each reply reads the role again from the
   database. The button follows at the next page load. Users without a role get Edit too, while the assistant is open
   to all users: give them a role to restrict them. A role lowered to Hide drops the user's conversations at their
   next request.
3. **Data changes off.** Leave `assistant.dataChanges` out of `onCourse.yml` or set it to `false` (the default). With it off, the AI model isn't offered the tools that propose changes (`propose_class_fee` for class fees, `propose_saved_filter` for saving a list search as a filter, `propose_automation` for a new automation built only from approved blocks and saved disabled), a call of them is refused, and no change can be confirmed or undone: `POST /a/v1/assistant/changeSet/confirm` and `.../undo` answer 403. The assistant then only reads and explains how to make a change. Turn it on only after the go/no-go, and restart the instance.

   With it on, a proposed change shows on a review card with the values before and after, what it doesn't affect and any warnings. Nothing changes until the user clicks **Confirm** on the card, which is offered only when their role allows every change. Confirm checks the permissions again, refuses the change when a record changed since the proposal, and saves all the changes in one transaction or none. The audit log shows them with source `ASSISTANT`, the user's message, the values before and after, and the change set's id (`changeSetRef`). Proposals expire with the login session, and when the user restarts the chat. Guidance only is enforced by the server: with it on, nothing is proposed.

   **Records per proposal.** One proposal can change at most `assistant.maxRecordsPerChangeSet` records, 50 by default (from 1 to 1000), so that one click can't change thousands of records. Every record Confirm writes counts once: a class fee writes the class and its fee (`ClassCost`), so the default allows 25 classes per card; a new automation or saved filter is one record. A larger proposal is refused before any card is shown, and the assistant tells the user how many records it would change, the limit, and to narrow it down, e.g. into smaller groups. Confirm checks the limit again with the current configuration and refuses with 403. Change it in `onCourse.yml` and restart the instance.

   After Confirm the card offers **Undo** during the same login session, until the user restarts the chat. Undo writes the changed fields back to their values before the change, with the same permission check and locks as Confirm, in one transaction. It is refused, changing nothing, when any of the records changed since, and the card then stops offering it. What Undo can't reverse (for class fees: enrolments made at the new fee meanwhile, and what the website showed) is listed on the card before Confirm. The audit log shows the undo as action `UNDO` with source `ASSISTANT`, the values before and after the undo, and the same `changeSetRef`.

   Automation drafts (`propose_automation`, SST-263) are offered only to users whose role may create automations (Scripts, the permission of the Automations screen's Save of a new automation, with the scripting licence); anyone else gets a refusal naming the roles that can. The assistant builds the automation only from the approved blocks of the Automations screen (a trigger, then query, message and report blocks) and a structural check refuses anything else, so it never writes free-form Groovy, imports or credentials. Confirm saves it as **Installed but disabled**; enabling it stays a human action on the Automations screen, and no tool of the assistant runs a script. The audit log shows the new automation with source `ASSISTANT` and its values after the save. Undo isn't offered for it: the user deletes it on the Automations screen. Requiring a second admin's approval for automations that send messages, change many records or touch money (Q13) isn't part of this yet.
4. Send a test message as an admin and rate the reply. Check that Preferences shows 1 reply and the feedback count.

To switch off: turn **Enable onCourse Assistant** off. Conversations are cleared, and usage and feedback stay.

Before the go/no-go, run the evaluation set against Bedrock and attach its results to SST-273: see
[assistant-evaluation.md](assistant-evaluation.md).

## 4. Baseline capture

**Weekly active users (WAU).** Users who got at least one reply in a Monday–Sunday week. Read it:

- from `GET /a/v1/assistant/usage` → `weeklyActiveUsers` (last 8 weeks), as an admin, e.g.
  `curl -u <admin login> https://<instance>/a/v1/assistant/usage`; or
- from the database:

  ```sql
  SELECT DATE_SUB(DATE(createdOn), INTERVAL WEEKDAY(createdOn) DAY) AS weekStart,
         COUNT(DISTINCT systemUserId) AS activeUsers,
         COUNT(*) AS replies,
         SUM(estimatedCost) AS estimatedCostUsd
  FROM AssistantUsage
  WHERE answered = 1
  GROUP BY weekStart
  ORDER BY weekStart;
  ```

Record each pilot instance's eligible users (admins) next to WAU, so adoption is WAU ÷ eligible users.

**Setup time (course plus classes).** This is measured outside the assistant. Before switch-on, time 3–5 routine setups per pilot college: create a course and schedule its classes, from start to the last class saved. Record who did it and the minutes. Repeat the same tasks during the pilot with the assistant's guidance. The audit log (Audit, with `source` set since SST-276) gives the created/modified timestamps per record, if a stopwatch figure isn't available.

**Feedback.** Read `GET /a/v1/assistant/feedback?limit=1000` weekly. Triage the thumbs-down comments into known issues for the go/no-go.

## 5. Checklist for ops

- [ ] Profile, tags and IAM per pilot instance (2.1, 2.2)
- [ ] `inferenceProfileArn` in each pilot `onCourse.yml`, restart, test message (2.3)
- [ ] Cost allocation tags activated and the Cost Explorer report saved (2.4)
- [ ] Preferences set per pilot instance, with the Default server time zone of the college's state (3, 6)
- [ ] Baseline setup times recorded before switch-on (4)
- [ ] Weekly: WAU, estimated cost vs Cost Explorer, feedback triage (4)

## 6. Public holidays in timetable checks (M-09, N-09)

`check_conflicts`, `find_free_rooms` and `find_available_tutors` count two kinds of holiday: the holidays the college
entered in onCourse (Preferences › Holidays), and the public holidays of the college's state or territory. The state
comes from Preferences › College › **Default server time zone**:

| Time zone | State |
|---|---|
| `Australia/Canberra`, `Australia/ACT` | ACT |
| `Australia/Sydney`, `Australia/NSW`, `Australia/Broken_Hill`, `Australia/Yancowinna`, `Australia/Lord_Howe`, `Australia/LHI` | NSW |
| `Australia/Melbourne`, `Australia/Victoria` | VIC |
| `Australia/Brisbane`, `Australia/Queensland`, `Australia/Lindeman` | QLD |
| `Australia/Adelaide`, `Australia/South` | SA |
| `Australia/Perth`, `Australia/West`, `Australia/Eucla` | WA |
| `Australia/Hobart`, `Australia/Tasmania`, `Australia/Currie` | TAS |
| `Australia/Darwin`, `Australia/North` | NT |

When the preference isn't set or isn't an Australian zone, only the holidays the college entered count, and the tools
tell the model so; it can say so in the reply. Every site of the college gets the state's public holidays, whatever
the site's own time zone, but a session's day is taken in its site's time zone, as for the holidays the college
entered. A public holiday on a day the college entered an all-day holiday for is listed once, as the college's.

The dates are worked out in code from each state's rules (`AustralianPublicHolidays` in
`server/src/main/groovy/ish/oncourse/server/timetable/`): fixed dates, Easter, the nth Monday of a month, and the
weekday added, or moved to, when a holiday falls on a weekend. Its tests pin 2026 and 2027 (and 2028 for QLD, SA and
WA) to the published lists. Only state-wide full-day public holidays count. Left out:

- part-day holidays: Christmas Eve evening (QLD, SA, NT) and New Year's Eve evening (SA, NT);
- regional holidays: show days (e.g. the Royal Queensland Show), the Royal Hobart Regatta, Recreation Day (TAS),
  regional King's Birthday days (WA) and council holidays in place of Melbourne Cup Day;
- days that aren't for everyone: Bank Holiday (NSW, ACT), Easter Tuesday (TAS public service);
- days a government sets each year: the Friday before the AFL Grand Final (VIC) is in a table, with 2026 only so far;
  WA Show Day (new in 2028) isn't listed. The NSW additional Monday for Anzac Day on a weekend is applied in 2026 and
  2027, the years the NSW page lists it for (Anzac Day next falls on a weekend in 2032).

Once a year, before the new year's timetables are checked, compare the next year's dates with the state pages and add
the announced Grand Final Friday to `VIC_GRAND_FINAL_FRIDAY` (and any new NSW Anzac years to
`NSW_ANZAC_DAY_ADDITIONAL_DAY_YEARS`). Changes in law (like the new WA holidays from 2028) need
a code change.

## 7. Schedule proposals (M-07, M-08, M-10)

`plan_schedule` proposes the sessions of a new class from a short request, such as "HLTAID011 in Sydney, Room 2,
9:00am–4:30pm, 4 Saturdays from 5 Dec, 12 places", and shows them on a **schedule card**. It is read-only: nothing is
created or saved, so it is offered while data changes are off and with Guidance only on. A later "Create classes"
(M-11) can take the card's data as it is: the course id, the places, and each session's date, times, room id and
tutor's contact id, in the time zone the card gives.

How it works:

- **Dates.** The model gives the pattern, never the dates: the first date, the weekdays, and a number of sessions (at
  most 20) or an end date, with the times. onCourse works out the days in the site's time zone (the college's without
  a site). It refuses a first date before today, or one whose weekday isn't one of the weekdays given, so a wrong year
  comes back to the model.
- **Checks.** Each session is checked as the user against the saved timetable, by the rules of `check_conflicts`:
  rooms booked by classes that aren't cancelled, tutors rostered on other sessions, room, site, tutor and course
  unavailability, the holidays the college entered and the public holidays of its state (section 6). The bookings and
  rosters are read once for all the sessions. The proposed sessions are of one class on different days, so they can't
  clash with each other.
- **Resolving.** A day ruled out (a holiday, or the course or site unavailable) moves its session to the next free day
  of the pattern after the last session, so the class keeps its number of sessions and the other sessions keep their
  days; with an end date the day is skipped. A booked or
  unavailable room moves to another room of the same site that seats the places and is free, a room used for another
  session first. A busy tutor is replaced by another tutor who has taught the course and is free. Without a room, the
  room of the site that seats the places and is free most is chosen; without a tutor, the tutor of the course who is
  free most. Anything it can't resolve is kept and flagged "clash left".
- **The card** lists the sessions, and each change with its reason in an amber warning, e.g. "Sat 26 Dec is a public
  holiday (Boxing Day, NSW) → session 4 moved to Sat 2 Jan" or "Sat 19 Dec: Room 2 is booked by HLTAID011-3
  (09:00–12:00) → Room 3". **Show conflicts** lists the clashes found before the changes, with links to their classes.

Permissions and personal data: it needs Class and Course view, and Room and Site view when a site or room is given.
Tutors are checked and proposed only for a user whose role can view contacts. Tutors' names appear on the card only,
which only the user sees; the model gets the days, rooms, classes and holidays, never a tutor's name. So the tool
runs whether or not the college allows student data, like `check_conflicts`. A tutor's unavailability is never
explained, on the card either.

The tool isn't strict on Bedrock (`AssistantNonStrictTool`), so the compiled grammar of the strict tools stays the one
Bedrock accepted (SST-264, F13); it checks its own input. Before the pilot, run one message with data changes on and
one with them off against the eval profile, e.g. the `feature-schedule-*` cases of the evaluation set.

## 8. Under-enrolled classes (A-07) and tutor suggestions (A-05)

Both tools are read-only and show a **table card**. Neither is strict on Bedrock (`AssistantNonStrictTool`), and both
read periods and dates in the college's time zone.

**`list_under_enrolled_classes`** answers the **Under-enrolled classes** chip and "Which January classes are under 50%
full?". It lists the classes that start in a period with fewer enrolments than their minimum places, or less than a
given percentage of their maximum places taken.

- Without a period it takes the next 4 weeks, today included, and the answer says so.
- It counts the enrolments `report_figures` counts for capacity: Active, Awaiting confirmation, Not processed and In
  transaction. Cancelled classes are left out. As many enrolments as the minimum isn't under it, and a class with no
  minimum set is never listed.
- Classes without a start date, e.g. self-paced ones, belong to no period and are left out; the result says so.
- For merging it gives up to 3 other upcoming classes of the same course, starting at most 13 weeks after the period,
  with free places for all the students of the class.
- It lists at most 30 classes, by start date, with the total.
- It needs Class, Enrolment and Course view. Sites are named only with Site view. It returns counts, never students, so
  it runs while **Allow student data to be sent to the AI model** is off, like `check_side_effects`.

**`suggest_tutors`** answers "Suggest tutors for a First Aid class" without a date or time. It ranks the tutors by how
many classes of the course they taught, then by classes of courses that share a unit with it, with the last class of
each.

- It counts classes that have started and aren't cancelled, in the last 12 months or the period asked for. Tutors who
  have finished are left out. It lists at most 20 tutors.
- With a day and times it also says who is available, by the check of `find_available_tutors`: a busy tutor shows only
  the kind of clash.
- It needs Contact, Class and Course view. Courses that share a unit count only for a user who may view units
  (Qualification reference data).
- Tutors' names are personal data, so, like `find_available_tutors`, it isn't offered while **Allow student data to be
  sent to the AI model** is off, the pilot's default.

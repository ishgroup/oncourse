# onCourse Assistant: in-links and prefilled screens

The onCourse Assistant can't change records itself. Instead it offers a **link card** under its reply: an IN-LINK
card that opens a record, or a screen for a new record that is already prefilled. The user reviews the screen and
saves it, and their own permissions apply. The panel stays open with the conversation.

A screen opens only when the user clicks the card: every link tool's result tells the model so, and the reply says that
the link below opens the screen, not that it was opened.

The model never writes URLs of onCourse screens. (It passes the URL of a help page that `search_help_docs` found to
`show_steps`, which shows it as "Read more" under the steps.) To link to a screen, it calls one of the tools of kind LINK, and the server builds the card:

- `link_to_record` opens a record.
- `prefill_screen` opens one of the screens below, prefilled from a record.
- `prefill_new_course` and `prefill_new_email_template` open the new course and new email template screens, prefilled
  with values the model drafts (see [New records prefilled with drafted values](#new-records-prefilled-with-drafted-values)).
- `prefill_duplicate_classes` opens the class list with onCourse's Duplicate dialog prefilled (see
  [Duplicating classes into a new term](#duplicating-classes-into-a-new-term)).

Choices aren't links: `offer_choices` (see [Clarifying questions](#clarifying-questions)) shows records as choices
the user clicks, which send their answer as the user's next message.

The server code lives in `server/src/main/groovy/ish/oncourse/server/assistant/tool/`: `LinkToRecordTool`,
`PrefillScreenTool`, `PrefillNewCourseTool`, `PrefillNewEmailTemplateTool`, `PrefillDuplicateClassesTool`,
`OfferChoicesTool`, `AssistantLinks` and `AssistantToolExecutor.executeLink`.

## How a link is checked

Before a card is made, `AssistantToolExecutor` checks the following, in order:

1. **Allow-list.** The entity and the screen must be one of those listed below, and the reference must have the
   right form. Anything else is an invalid input error.
2. **Deny-list.** No operation of the link may be in a deny-listed area (`AssistantDenyList`). The only exception is
   the new-record screens in `AssistantDenyList.LINKABLE_SCREENS`, described below. This applies to every user,
   admins included.
3. **Permissions.** The user's role must allow every operation of the link, checked with `IPermissionService`
   against the REST API operation:
   - viewing the record: `GET /v1/list/entity/<entity>/<id>`;
   - for a prefilled screen, also creating its record: the `POST` operation in the table below.

   If the role doesn't allow it, no card is shown. The model is told which roles can do it.
4. **The record exists.** The reference is looked up in the database, and some screens also check the record's
   state (see below). If the record isn't found, or isn't in the right state, the model gets an error and no card is
   shown.
5. **At most 5 links per reply.** The same link again (the same route) is shown once and doesn't count again.

A prefilled field is marked on the screen with "Prefilled by onCourse Assistant" until the user leaves the screen.
Checkout has no fields to mark one by one, so it shows a notice the user can dismiss.

## Records (`link_to_record`)

| Entity | How the model refers to it | Route |
|---|---|---|
| Contact | record id | `/contact/<id>` |
| Course | course code, e.g. `HLTAID011`, or `id:<id>` | `/course/<id>` |
| CourseClass | course code and class code, e.g. `HLTAID011-3`, or `id:<id>` | `/class/<id>` |
| Invoice | invoice number, e.g. `304` | `/invoice/<id>` |
| Enrolment | record id | `/enrolment/<id>` |
| Lead | record id | `/lead/<id>` |
| Room | record id | `/room/<id>` |
| Site | record id | `/site/<id>` |

The permission needed is view, through `GET /v1/list/entity/<entity>/<id>`.

`id:<id>` is the reference a page note gives the model: when the user's page is a contact, class or course record
(`/contact/<id>`, `/class/<id>`, `/course/<id>`), the model gets the entity and id before the user's message, and
the code of a class or course the user may view (e.g. `DaNa-4`), so that "this class" means the class on the page and the
reply can name it. No other data of the record is given, and of a contact only the id. The prompt tells the model never to show ids. A list without a record open, a new record, or a message that names another record of that entity
(e.g. a choice "(contact 7)") gets no note.

## Prefilled screens (`prefill_screen`)

| Screen | Prefilled from | Route | Prefilled fields | Permission (create) | Record must be |
|---|---|---|---|---|---|
| `refund` (Payment out) | Invoice | `/paymentOut/new?invoiceId=<id>` | payee, the credit note, amount | `POST /v1/list/entity/paymentOut` | a credit note (amount owing < 0) |
| `checkout` | Contact | `/checkout?contactId=<id>` | contact | `POST /v1/checkout/submitPayment` | |
| `checkout` | CourseClass | `/checkout?courseClassId=<id>` | class | `POST /v1/checkout/submitPayment` | |
| `checkout` | Invoice | `/checkout?invoiceId=<id>` | contact, invoice | `POST /v1/checkout/submitPayment` | owing (amount owing > 0) |
| `new_class` | Course | `/class/new?courseId=<id>` | course, class code | `POST /v1/list/entity/courseClass` | |
| `new_lead` | Contact | `/lead/new?contactId=<id>` | contact | `POST /v1/list/entity/lead` | |
| `new_prior_learning` | Contact | `/priorLearning/new?contactId=<id>` | contact | `POST /v1/list/entity/priorLearning` | |
| `new_invoice` | Contact | `/invoice/new?contactId=<id>` | contact and billing address | `POST /v1/list/entity/invoice` | |

Viewing the record the screen is prefilled from is also required.

Routes carry only record ids, never names or other personal data, which would end up in browser history, logs and
referrers. The screen looks the record up.

If the edit view on screen has unsaved changes, following a link first asks the user to discard them (onCourse's
usual unsaved-changes confirm). Screens that guard leaving themselves (`RouteChangeConfirm`, e.g. preferences) ask
with their own confirm.

The refund screen leaves the **payment type empty**: the user picks how the money goes back. For example, "Refund
Invoice 304" opens Payment out for the credit note #304, with its contact, the credit note and the amount filled in.
To refund an invoice that has been paid, the user first credits it, and the model is told how.

## New records prefilled with drafted values (`prefill_new_course`, `prefill_new_email_template`)

Some screens are prefilled with values the model drafts rather than from a record: "Create a new traineeship course
with the Fashion Design qualification" (M-05/M-06), or "Create an email template reminding students their class starts
tomorrow" (G-02). The model never saves them: the user reviews the screen, completes it and saves it.

| Tool | Screen (route) | Prefilled fields | Permission (create) | Also checked |
|---|---|---|---|---|
| `prefill_new_course` | new course, `/course/new` | name; code, if the user gave one; Traineeship; qualification (VET tab), with its national code, level and field of education | `POST /v1/list/entity/course` | viewing qualifications, `GET /v1/list/entity/qualification/<id>`, when one is given |
| `prefill_new_email_template` | new message template, `/automation/email-template/new` | name, key code, entity (the records it is for), type Email, subject, text body and HTML body | `POST /v1/list/entity/emailTemplate` | viewing the template's entity, `GET /v1/list/entity/<entity>/<id>` |

**How the values travel.** The route is only the screen's path: names and bodies never go into a URL (browser history,
logs, referrers), and a template body wouldn't fit. The card carries the values (`prefillValues`, by the name of the
form's field). When the user clicks the card, the client keeps them with the prefill state, opens the screen, and the
screen reads them once as it initialises the new record, then drops them; the marks stay until the user leaves the
screen. A click with a modifier key (a new tab) opens the screen empty. The client applies only the fields it knows for
each screen.

**Checks.** Besides the checks above (the deny-list, the permissions, at most 5 links):

- The tools aren't strict on Bedrock (see `AssistantToolRegistry.definition`): its grammar of strict tools is near its
  limit (SST-264, F13). They check the shape of all of their input themselves (`ProposeToolsInputTest`).
- With Guidance only on, both are refused by the server, not only by the prompt.
- Calling one again in a reply replaces its earlier card: both drafts share a route.
- The course name is one line, at most 200 characters; the code, if any, has the form the course screen accepts and no
  course has it yet. The qualification is looked up as the user, by its national code or its title, with or without
  its level. When several match, e.g. two releases of Certificate IV in Fashion Design, the model is told to
  offer them with `offer_choices`, so the user clicks one; when more than 8 do, it gets only their number and asks for
  the national code or more of the title; when none does, it says so. It never picks one itself. The level, national code and field of
  education are read from the qualification, as the VET tab would fill them; a traineeship is also marked as
  satisfying the complete qualification, as the Traineeship checkbox does.
- **L-06, no invented course data.** The model never invents a course code or a qualification. A code is refused
  unless the user wrote it in the conversation (a whole word, any case), so the model leaves it for the user. The
  qualification's words, other than level words such as "Certificate IV in", must be in the user's own messages; a
  level alone, e.g. "Diploma", must be the user's too. The assistant's answers never count, also when they list the
  qualifications a search matched: the user picks one by writing it, e.g. its national code, or by clicking a choice, whose
  reference, e.g. "(qualification 12)", is then in their message. Anything else is refused (`PrefillNewCourseTool.notGivenByUser`, before any permission check or lookup). A qualification that isn't
  in onCourse is reported as not found: it may be a college's own, not on training.gov.au. The tool takes no fee or
  units. The system prompt has the same rule for every answer: never invent unit or qualification codes and details,
  fees, prices or policy.
- The email template is for Contact, Enrolment, CourseClass, Invoice or Lead records, and its name is unused. The key
  code is `custom.` and the name, unique. The HTML body is the text body, escaped, in paragraphs.

**Template bodies are code.** onCourse renders a template's subject and bodies with Groovy's `SimpleTemplateEngine`
(`TemplateService`): `${...}`, `$name` and `<% %>` in them run as Groovy with the server's full rights whenever a message
is sent, and Groovy reads `\u0024` as `$` before it parses (checked: `\u0024{1+1}` renders `2`). So a drafted subject or body
holds no code: only plain text and whole placeholders from a fixed list, each a property path that only reads a value:

- every template: `${to.firstName}`, `${to.lastName}`, `${to.fullName}`, `${preference.college.name}`;
- Enrolment: `${enrolment.courseClass.course.name}`, `${enrolment.courseClass.course.code}`,
  `${enrolment.courseClass.uniqueCode}`;
- CourseClass: `${courseClass.course.name}`, `${courseClass.course.code}`, `${courseClass.uniqueCode}`;
- Invoice: `${invoice.invoiceNumber}`, `${invoice.amountOwing}`.

Any other `$`, `<%`, `%>`, backslash, or invisible or control character is refused, not escaped, so the screen shows
exactly the text that is sent (`PrefillNewEmailTemplateToolTest` renders drafts through the engine). The user may still
edit the template into anything their role allows, as on any template.

**No deny-list exception.** Courses and email templates aren't deny-listed, so nothing is added to
`AssistantDenyList.LINKABLE_SCREENS`.

## Duplicating classes into a new term

"Copy all Term 1 classes into Term 2" (A-02). The assistant doesn't create classes: `prefill_duplicate_classes` offers
a card that opens the class list, searched for the classes to copy, with onCourse's Duplicate dialog open over it,
prefilled. The user reviews the dialog's timetable of the copies and clicks Duplicate themselves.

| Tool | Screen (route) | Prefilled | Permission | Also checked |
|---|---|---|---|---|
| `prefill_duplicate_classes` | class list, `/class?search=id in (<ids>)`, and its Duplicate dialog | the classes (the dialog's selection); "Advance all classes by N days"; parts the user asked to leave out unticked (tutors, tutor roster overrides, sites and rooms, budget, training plan, discounts, VET fields, assessment tasks, class notes) | `POST /v1/list/entity/courseClass/duplicate` (the dialog's Duplicate) | viewing classes, `GET /v1/list/entity/courseClass/<id>` |

- **Finding the classes.** The model gives an AQL search of the classes, which is validated and run as the user. The
  search may read only the classes' own details (course, dates, site, room, tags): a search that reads students,
  payments or other deny-listed data is refused (a link tool's input isn't checked by the executor, so the tool checks
  it with `count_records`' check). At most 50 classes (L-10): a search that matches more is refused, never cut short,
  as "copy all" must copy all. Traineeship classes are refused: the Duplicate dialog doesn't copy them, they are copied
  one at a time with "Duplicate traineeship and enrol". The model is told how many are cancelled.
- **The shift.** onCourse stores no term dates, so the model never assumes them: it asks which dates the term to copy
  ran and when the copies start. The tool takes the new term's start with the old term's start (`startsOn` and
  `fromDate`: each class keeps its place in the term), the date the first copied class starts (`startsOn` alone,
  counted from the earliest class's start, as the dialog counts), or a number of days (`days`). It refuses any of them
  unless the user wrote it in the conversation (a date as `2027-04-26`, `26/4` or with the month's name, e.g.
  "26 April"; a shift as "91 days" or "13 weeks"; "Term 2" isn't a date). It tells the model when the shift isn't whole
  weeks, so the copies run on other weekdays. The search of the classes uses whole days, e.g.
  `startDateTime in 2027-02-01 .. 2027-04-09`, both days included. Classes without sessions have no dates to move: the days aren't
  prefilled then.
- **Parts left out** are unticked only when the user asked for it in their words (`LeaveOutRequest`): the part's name
  as whole words, after a leave-out cue in the same sentence ("without the tutors", "no budget", "don't copy the class
  notes", "leave the tutors out"). A negated cue keeps the part ("don't leave out the tutors", "keep the tutors"), a
  copy verb keeps the part unless a negator is right before it ("don't forget to copy the tutors" keeps them), a comma
  right after a cue ends it ("No, the tutors stay"), "except" after a leave-out cue
  keeps the parts after it ("leave out everything except the tutors"), and the user's last mention in the conversation
  decides. Other phrasings, e.g. "everything but the tutors", aren't taken:
  the model then leaves nothing out and the user unticks it in the dialog. The unticked parts are the dialog form's
  initial values, so they stay after a reset, e.g. after a failed Duplicate.
- **How the values travel.** The route carries only the classes' ids, as the list's search, so a click with a modifier
  key opens the list searched, without the dialog. The card carries the dialog's values (`classIds`, `daysTo` and the
  unticked parts). The class list opens the dialog once with them and drops them; the dialog marks the prefilled
  fields. The dialog then works as from the cogwheel: Duplicate creates the copies and refreshes the list.
- With Guidance only on, the tool is refused by the server, as the other prefill tools are.

## Clarifying questions

When a request is ambiguous, the assistant asks one short question rather than guess (A-23): which site, course,
class or person, or essentials that are missing, such as dates or times. The system prompt has the rule; it doesn't ask
when the page note, the conversation or a tool result already makes it clear.

When the answer is one of some records, `offer_choices` shows them as choices under the reply, as `look_up_student`
does for students with the same name. The model gives only the entity (Site, Room, Course, CourseClass or
Qualification) and an AQL search of the candidates; the records are looked up as the user, with the permission of
viewing them and the same checks of what the search reads as `count_records`. Every label is built from a record,
never from the model's text (L-06), e.g. "Sydney", "Lab · Parramatta" or "HLTAID011-1 Provide First Aid · 1 Feb 2027 ·
Sydney", one line of at most 60 characters a part, without control characters. A click sends the label with the
record's reference as the user's next message, e.g. "Sydney (site 1)" or "... (class 1)"; "(class N)" and "(course N)"
also tell the page note that the message names another record. At most 8 choices; one match needs no question and
shows no card. The tool isn't strict on Bedrock, like the prefill tools.

## Deny-list exception

Payments and refunds (`/list/entity/paymentOut`, `/checkout`) and certificates and outcomes
(`/list/entity/priorLearning`) are deny-listed: the assistant never does anything there. LINK tools may still open
these new-record screens:

- `POST /list/entity/paymentOut`: the refund screen;
- `POST /checkout/submitPayment`: checkout;
- `POST /list/entity/priorLearning`: new prior learning.

Opening a screen changes no data. The user completes and saves it, and their own permissions apply. The link is only
offered when their role allows creating the record. The assistant itself still never takes a payment, makes a
refund or records an outcome, because the tools that change records stay refused in these areas. Records in
deny-listed areas, such as an existing payment out, are never linked to. Any other deny-listed operation is refused
to every user, admins included.

## Not supported

- **Links to records in deny-listed areas** (payments, certificates, outcomes, users, roles, settings, and so on).
  Their areas are deny-listed, so `link_to_record` doesn't list them.
- **Contacts, enrolments, leads, rooms and sites referred to by name.** A name can match several records, so the model
  refers to these records by id, which it gets from a read tool.
- **Screens that change several records at once**, such as cancelling or transferring an enrolment, or bulk edits.
  Those flows start from a list selection and a dialog rather than a route.
- **Prefilling free-text fields of `prefill_screen`.** There the model chooses the screen and the record, and the
  fields are filled from the record in the database. Only the two new-record screens above take text the model
  writes, checked as described there.
- **Fees, units and other course details.** The new course screen is prefilled with the name, code, Traineeship and
  qualification only; the user adds the rest.

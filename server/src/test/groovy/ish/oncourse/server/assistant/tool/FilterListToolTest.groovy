/*
 * Copyright ish group pty ltd 2026.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

package ish.oncourse.server.assistant.tool

import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Provider
import groovy.json.JsonSlurper
import groovy.transform.CompileStatic
import ish.DatabaseSetup
import ish.TestWithDatabase
import ish.oncourse.aql.AqlService
import ish.oncourse.server.ICayenneService
import ish.oncourse.server.PreferenceController
import ish.oncourse.server.assistant.AssistantConfig
import ish.oncourse.server.assistant.AssistantConversationService
import ish.oncourse.server.assistant.AssistantToolLoop
import ish.oncourse.server.assistant.model.ModelMessage
import ish.oncourse.server.assistant.model.ModelReply
import ish.oncourse.server.assistant.model.ModelToolCall
import ish.oncourse.server.assistant.model.ModelToolResult
import ish.oncourse.server.assistant.model.ScriptedModelProvider
import ish.oncourse.server.cayenne.SystemUser
import ish.oncourse.server.security.api.IPermissionService
import ish.oncourse.server.security.api.PermissionServiceFactory
import ish.oncourse.server.services.ISystemUserService
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static org.mockito.Mockito.mock
import static org.mockito.Mockito.when

/**
 * filter_list turns a request for records into an AQL search of a list, validated and counted as the current user
 * before its card is shown. Users and roles: see assistantToolDataSet.xml.
 */
@CompileStatic
@DatabaseSetup(value = 'ish/oncourse/server/assistant/assistantToolDataSet.xml')
class FilterListToolTest extends TestWithDatabase {

    private static final Long ADMIN_ID = 1L
    private static final Long TINA_ID = 2L

    private ISystemUserService users
    private IPermissionService permissionService
    private PreferenceController preferences
    private FilterListTool filterList

    @BeforeEach
    void createPermissionService() {
        users = mock(ISystemUserService)
        preferences = injector.getInstance(PreferenceController)
        preferences.setAssistantStudentDataAllowed(false)
        ICayenneService cayenneService = injector.getInstance(ICayenneService)
        AqlService aqlService = injector.getInstance(AqlService)
        filterList = new FilterListTool(cayenneService, aqlService, new CountRecordsTool(cayenneService, aqlService))

        // permissions of the real REST API, as configured in application.yml
        PermissionServiceFactory factory = new PermissionServiceFactory()
        factory.setApiPackage('ish.oncourse.server.api.v1.service')
        IPermissionService[] created = new IPermissionService[1]
        ISystemUserService currentUsers = users
        permissionService = factory.createPermissionService(Guice.createInjector(new AbstractModule() {
            @Override
            protected void configure() {
                bind(ISystemUserService).toInstance(currentUsers)
                bind(IPermissionService).toProvider(new Provider<IPermissionService>() {
                    @Override
                    IPermissionService get() {
                        return created[0]
                    }
                })
            }
        }))
        created[0] = permissionService
    }

    private AssistantToolExecutor executor() {
        return new AssistantToolExecutor(permissionService, preferences, injector.getInstance(ICayenneService),
                new AssistantToolRegistry([filterList as AssistantTool]))
    }

    private ModelToolResult filter(String entity, String aql, List<AssistantCard> cards,
                                   String explanation = 'Rooms with more than 20 seats') {
        return executor().execute(new ModelToolCall('call-1', FilterListTool.NAME,
                [entity: entity, aql: aql, explanation: explanation] as Map<String, Object>), false,
                new AssistantToolExecutor.RoleCache(), cards)
    }

    @Test
    void validSearchShowsACardWithTheCount() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = filter('room', 'seatedCapacity > 20', cards)

        Assertions.assertFalse(result.error, result.content)
        Map data = data(result)
        Assertions.assertEquals('Room', data.entity)
        Assertions.assertEquals(3, data.count)
        Assertions.assertNotNull(data.asOf)

        Assertions.assertEquals(1, cards.size())
        AssistantCard card = cards[0]
        Assertions.assertTrue(card.filterCard)
        Assertions.assertEquals(AssistantCard.FILTER, card.type)
        Assertions.assertEquals('Rooms', card.title)
        // the list route without a query: the client adds the search, which the user may have edited
        Assertions.assertEquals('/room', card.route)
        Assertions.assertEquals('Room', card.entity)
        Assertions.assertEquals('seatedCapacity > 20', card.search)
        Assertions.assertEquals(3L, card.count)
        Assertions.assertEquals('Rooms with more than 20 seats', card.explanation)
        Assertions.assertNull(card.screen)
        Assertions.assertTrue(card.prefilledFields.isEmpty())
    }

    /**
     * An invalid search goes back to the model with the compiler errors, so it can correct it, and never onto a card.
     */
    @Test
    void invalidSearchGoesBackToTheModelWithoutACard() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult result = filter('Room', 'seatedCapacity >', cards)

        Assertions.assertTrue(result.error)
        // the compiler errors may quote the search: they come as untrusted data
        Assertions.assertTrue(result.content.contains(AssistantToolExecutor.DATA_START), result.content)
        String error = data(result).error as String
        Assertions.assertTrue(error.startsWith('The AQL search is invalid, so no card was shown.'), error)
        Assertions.assertTrue(error.contains('AQL errors: '), error)
        Assertions.assertFalse(error.endsWith('AQL errors: unknown'), error)
        Assertions.assertTrue(cards.isEmpty())

        ModelToolResult unknownField = filter('Room', 'spaceshipCount > 2', cards)
        Assertions.assertTrue(unknownField.error, unknownField.content)
        Assertions.assertTrue(cards.isEmpty())
    }

    @Test
    void noViewPermissionIsRefusedWithoutACard() {
        loginAs(TINA_ID)
        preferences.setAssistantStudentDataAllowed(true)
        List<AssistantCard> cards = []
        Assertions.assertFalse(permissionService.hasAccess('/a/v1/list/count?entity=Enrolment', 'GET').successful)

        ModelToolResult refused = filter('Enrolment', 'status is SUCCESS', cards, 'Successful enrolments')

        Assertions.assertTrue(refused.error)
        Assertions.assertTrue(refused.content.startsWith("Refused: the user's role doesn't allow this."), refused.content)
        Assertions.assertTrue(refused.content.contains('Roles that allow it: Enrolment officer, Registrar.'), refused.content)
        Assertions.assertTrue(cards.isEmpty())

        // the rooms the role can view still filter
        ModelToolResult rooms = filter('Room', 'seatedCapacity > 20', cards)
        Assertions.assertFalse(rooms.error, rooms.content)
        Assertions.assertEquals(1, cards.size())
    }

    /**
     * The example request of the ticket compiles: classes next month at a site with fewer than 5 enrolments. The
     * enrolment count reads enrolments, so it is student data, as for count_records.
     */
    @Test
    void classesByDateSiteAndEnrolmentsAreFiltered() {
        loginAs(ADMIN_ID)
        String aql = "startDateTime next month and room.site.name is 'Sydney' and enrolmentCount < 5"
        List<AssistantCard> cards = []

        ModelToolResult refused = filter('CourseClass', aql, cards, 'Classes at Sydney next month with fewer than 5 enrolments')
        Assertions.assertTrue(refused.content.startsWith(AssistantToolExecutor.STUDENT_DATA_REFUSED), refused.content)
        Assertions.assertTrue(cards.isEmpty())

        preferences.setAssistantStudentDataAllowed(true)
        ModelToolResult allowed = filter('CourseClass', aql, cards, 'Classes at Sydney next month with fewer than 5 enrolments')
        Assertions.assertFalse(allowed.error, allowed.content)
        Assertions.assertEquals(0, data(allowed).count)
        Assertions.assertEquals('/class', cards[0].route)
        Assertions.assertEquals('Classes', cards[0].title)
        Assertions.assertEquals(aql, cards[0].search)
    }

    @Test
    void wrongInputIsAnErrorTheModelCanCorrect() {
        loginAs(ADMIN_ID)
        List<AssistantCard> cards = []

        ModelToolResult unknown = filter('Spaceship', 'id > 0', cards)
        Assertions.assertTrue(unknown.error)
        Assertions.assertTrue(unknown.content.startsWith('Unknown entity. Filter the list of one of CourseClass,'), unknown.content)
        // the input isn't quoted outside untrusted data
        Assertions.assertFalse(unknown.content.contains('Spaceship'), unknown.content)
        // sessions have no list
        Assertions.assertTrue(filter('Session', 'id > 0', cards).content.startsWith('Unknown entity.'))
        Assertions.assertTrue(filter('Room', ' ', cards).content.startsWith('Give the AQL search of the list.'))
        Assertions.assertTrue(filter('Room', 'id > 0', cards, '').content.startsWith('Give the explanation'))
        Assertions.assertTrue(filter('Room', 'id > 0', cards, 'See **big** rooms').content.startsWith('Write the explanation as plain text'))
        Assertions.assertTrue(filter('Room', 'id > 0', cards, 'See https://example.com').content.startsWith('Write the explanation as plain text'))
        Assertions.assertTrue(cards.isEmpty())
    }

    @Test
    void deniedDataIsRefusedWithoutACard() {
        loginAs(ADMIN_ID)
        preferences.setAssistantStudentDataAllowed(true)
        List<AssistantCard> cards = []

        // contacts are searched like count_records searches them: personal data only with the college's consent
        ModelToolResult contacts = filter('Contact', "lastName is 'Smith'", cards, 'Contacts called Smith')
        Assertions.assertFalse(contacts.error, contacts.content)
        Assertions.assertEquals(1, cards.size())

        preferences.setAssistantStudentDataAllowed(false)
        cards.clear()
        ModelToolResult refused = filter('Contact', "lastName is 'Smith'", cards, 'Contacts called Smith')
        Assertions.assertTrue(refused.content.startsWith(AssistantToolExecutor.STUDENT_DATA_REFUSED), refused.content)
        Assertions.assertTrue(cards.isEmpty())
    }

    /**
     * The model corrects an invalid search with the compiler errors; only the valid search makes a card.
     */
    @Test
    void invalidSearchIsRetriedThroughTheLoop() {
        loginAs(ADMIN_ID)
        ScriptedModelProvider fake = new ScriptedModelProvider([
                'tool:filter_list {"entity": "Room", "aql": "seatedCapacity >", "explanation": "Rooms with more than 20 seats"}',
                'tool:filter_list {"entity": "Room", "aql": "seatedCapacity > 20", "explanation": "Rooms with more than 20 seats"}',
                'Here are the rooms with more than 20 seats.'])
        AssistantToolLoop loop = new AssistantToolLoop(new AssistantConfig(), new AssistantToolRegistry([filterList as AssistantTool]),
                executor())
        List<AssistantCard> cards = []

        ModelReply reply = loop.reply(fake, AssistantConversationService.SYSTEM_PROMPT, [ModelMessage.user('Show big rooms')], false, cards)

        Assertions.assertEquals('Here are the rooms with more than 20 seats.', reply.text)
        ModelToolResult invalid = fake.requests[1].messages.last().toolResults[0]
        Assertions.assertTrue(invalid.error, invalid.content)
        Assertions.assertTrue(invalid.content.contains('AQL errors'), invalid.content)
        Assertions.assertEquals(1, cards.size())
        Assertions.assertEquals('seatedCapacity > 20', cards[0].search)
        Assertions.assertEquals(3L, cards[0].count)
    }

    private void loginAs(Long id) {
        SystemUser user = getRecordWithId(cayenneContext, SystemUser, id)
        when(users.getCurrentUser()).thenReturn(user)
    }

    private static Map data(ModelToolResult result) {
        return new JsonSlurper().parseText(between(result.content)) as Map
    }

    private static String between(String content) {
        int start = content.indexOf(AssistantToolExecutor.DATA_START) + AssistantToolExecutor.DATA_START.length()
        return content.substring(start, content.lastIndexOf(AssistantToolExecutor.DATA_END)).trim()
    }
}

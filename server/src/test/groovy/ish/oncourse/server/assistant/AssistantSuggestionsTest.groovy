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

package ish.oncourse.server.assistant

import groovy.transform.CompileStatic
import ish.oncourse.server.assistant.model.ModelMessage
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.Test

/**
 * The next steps the model suggests at the end of its reply come out of the reply text, checked, and go back to the
 * model in the conversation.
 */
@CompileStatic
class AssistantSuggestionsTest {

    /**
     * The model is asked for the block in the system prompt, which is the same for every message, for the prompt cache.
     */
    @Test
    void systemPromptAsksForTheBlock() {
        String prompt = AssistantConversationService.SYSTEM_PROMPT
        Assertions.assertTrue(prompt.contains(AssistantSuggestions.OPEN_TAG))
        Assertions.assertTrue(prompt.contains(AssistantSuggestions.CLOSE_TAG))
        Assertions.assertTrue(prompt.contains('Guidance only'))
    }

    @Test
    void blockAtTheEndIsTakenOutOfTheReply() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                'There are 3 classes.\n\n<suggestions>Show these classes|Check their conflicts</suggestions>\n')

        Assertions.assertEquals('There are 3 classes.', parsed.text)
        Assertions.assertEquals(['Show these classes', 'Check their conflicts'], parsed.suggestions)
    }

    @Test
    void replyWithoutABlockStaysAsItWas() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse('There are 3 classes.  \n')

        Assertions.assertEquals('There are 3 classes.  \n', parsed.text)
        Assertions.assertEquals([], parsed.suggestions)
        Assertions.assertNull(AssistantSuggestions.parse(null).text)
    }

    @Test
    void suggestionsAreTrimmedAndAtMostThree() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                'Done.\n<suggestions>  One  | Two|Three |Four</suggestions>')

        Assertions.assertEquals('Done.', parsed.text)
        Assertions.assertEquals(['One', 'Two', 'Three'], parsed.suggestions)
    }

    @Test
    void blankDuplicateTooLongAndMarkupSuggestionsAreDropped() {
        String tooLong = 'x' * (AssistantSuggestions.MAX_LENGTH + 1)
        String longest = 'y' * AssistantSuggestions.MAX_LENGTH
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse('Done.\n<suggestions>' + [
                '', '  ', 'Show classes', 'show CLASSES', tooLong, '<b>Bold</b>', '**Bold**', '`code`',
                'Open [the class](/class/1)', 'See https://example.com', 'Visit www.example.com', 'Line\tbreak',
                '{"tool": "x"}', longest, 'Check conflicts', 'One too many'
        ].join('|') + '</suggestions>')

        Assertions.assertEquals('Done.', parsed.text)
        Assertions.assertEquals(['Show classes', longest, 'Check conflicts'], parsed.suggestions)
    }

    @Test
    void emptyBlockGivesNoSuggestions() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse('Done.\n\n<suggestions></suggestions>')

        Assertions.assertEquals('Done.', parsed.text)
        Assertions.assertEquals([], parsed.suggestions)
    }

    /**
     * A reply cut short leaves the block unfinished: it is taken out, and gives no suggestions.
     */
    @Test
    void unfinishedBlockIsTakenOutAndGivesNone() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse('Done.\n\n<suggestions>Show these cla')

        Assertions.assertEquals('Done.', parsed.text)
        Assertions.assertEquals([], parsed.suggestions)
    }

    /**
     * The user never sees a block, wherever the model put it; the suggestions come from the last one.
     */
    @Test
    void everyBlockIsTakenOutAndTheLastGivesTheSuggestions() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                'First.<suggestions>Old one</suggestions>\n\nSecond.\n<suggestions>New one|Another</suggestions>')

        Assertions.assertEquals('First.\n\nSecond.', parsed.text)
        Assertions.assertEquals(['New one', 'Another'], parsed.suggestions)
    }

    /**
     * A literal tag in the prose, e.g. explaining the format, isn't a block: the reply keeps all its text.
     */
    @Test
    void literalTagWithoutClosingTagKeepsTheRestOfTheReply() {
        String reply = 'Use the <suggestions> tag to list next steps.\n\nMore steps here.'
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(reply)

        Assertions.assertEquals(reply, parsed.text)
        Assertions.assertEquals([], parsed.suggestions)

        // on the last line too, when it doesn't start the line
        Assertions.assertEquals('Wrap them in <suggestions> tags.', AssistantSuggestions.parse('Wrap them in <suggestions> tags.').text)
    }

    /**
     * A block that starts a line may go on over the next lines, e.g. a suggestion per line.
     */
    @Test
    void multiLineBlockIsTakenOutAndGivesItsSuggestions() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                'There are 3 classes.\n\n<suggestions>Show the class|\nCheck conflicts\nEmail the tutor</suggestions>')

        Assertions.assertEquals('There are 3 classes.', parsed.text)
        Assertions.assertEquals(['Show the class', 'Check conflicts', 'Email the tutor'], parsed.suggestions)
    }

    @Test
    void replyCutShortInsideAMultiLineBlockLosesOnlyTheBlock() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                'There are 3 classes.\n\n<suggestions>Show class|\nCheck')

        Assertions.assertEquals('There are 3 classes.', parsed.text)
        Assertions.assertEquals([], parsed.suggestions)
    }

    @Test
    void literalTagBeforeARealBlockKeepsTheTextBetween() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                'Use the <suggestions> tag.\n\nThere are 3 classes.\n\n<suggestions>Show these classes</suggestions>')

        Assertions.assertEquals('Use the <suggestions> tag.\n\nThere are 3 classes.', parsed.text)
        Assertions.assertEquals(['Show these classes'], parsed.suggestions)
    }

    /**
     * A literal tag that starts a line doesn't pair with the closing tag of a later real block.
     */
    @Test
    void literalTagStartingALineBeforeARealBlockKeepsTheTextBetween() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(
                '<suggestions> tags hold chips.\nHere are 3 classes.\n<suggestions>A|B</suggestions>')

        Assertions.assertEquals('<suggestions> tags hold chips.\nHere are 3 classes.', parsed.text)
        Assertions.assertEquals(['A', 'B'], parsed.suggestions)
    }

    /**
     * A literal tag that starts a line, with more prose after a blank line or longer than a block, isn't an
     * unfinished block: the reply keeps all its text.
     */
    @Test
    void literalTagStartingALineBeforeMoreProseKeepsTheRestOfTheReply() {
        String reply = 'Use the format:\n<suggestions> a|b\n\nThen continue with several more paragraphs.'
        Assertions.assertEquals(reply, AssistantSuggestions.parse(reply).text)

        String longer = 'Use the format:\n<suggestions> a|b\n' + ('Then continue with a long paragraph. ' * 20).trim()
        Assertions.assertEquals(longer, AssistantSuggestions.parse(longer).text)
    }

    @Test
    void closingTagWithoutBlockStays() {
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse('Use </suggestions> as you like.')

        Assertions.assertEquals('Use </suggestions> as you like.', parsed.text)
        Assertions.assertEquals([], parsed.suggestions)
    }

    /**
     * The model gets its answer back with the block, the same every time, and it parses back to the same answer.
     */
    @Test
    void renderedReplyParsesBackToTheSame() {
        String rendered = AssistantSuggestions.render('There are 3 classes.', ['Show these classes', 'Check their conflicts'])

        Assertions.assertEquals('There are 3 classes.\n\n<suggestions>Show these classes|Check their conflicts</suggestions>', rendered)
        AssistantSuggestions.Parsed parsed = AssistantSuggestions.parse(rendered)
        Assertions.assertEquals('There are 3 classes.', parsed.text)
        Assertions.assertEquals(['Show these classes', 'Check their conflicts'], parsed.suggestions)
        Assertions.assertEquals('No block.', AssistantSuggestions.render('No block.', []))
    }

    /**
     * The conversation keeps an answer without its block and the suggestions aside; the model gets the block back.
     */
    @Test
    void modelGetsItsAnswersBackWithTheirBlocks() {
        ModelMessage question = ModelMessage.user('How many classes?')
        ModelMessage answer = ModelMessage.assistant('There are 3.', 7L, ['Show them'])
        ModelMessage plain = ModelMessage.assistant('Hi.', 8L)

        List<ModelMessage> history = AssistantConversationService.withSuggestionsBlocks([question, answer, plain])

        Assertions.assertEquals([question, ModelMessage.assistant('There are 3.\n\n<suggestions>Show them</suggestions>'), plain],
                history)
        Assertions.assertEquals(7L, history[1].replyId)
        Assertions.assertSame(plain, history[2])
        // the kept answer stays as it was
        Assertions.assertEquals('There are 3.', answer.text)
        Assertions.assertEquals(['Show them'], answer.suggestions)
    }
}

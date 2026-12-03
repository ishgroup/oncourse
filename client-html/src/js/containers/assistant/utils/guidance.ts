/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { sendAssistantMessage } from '../actions';

/**
 * "Do it for me" under the steps of a reply: asks the assistant to do what the steps do. The conversation keeps only
 * the text of the messages, not the steps, so the message names what to do.
 */
export const assistantDoItForMe = (what: string) => sendAssistantMessage(`${$t("assistant_do_it_for_me")}: ${what}`);

/**
 * "Show me how" on a proposal of the assistant, e.g. a review card: asks for the steps to do it themselves, with
 * Guidance only for this message, so the assistant doesn't offer to do it again. The switch in the header stays as it is.
 */
export const assistantShowMeHow = (what: string) => sendAssistantMessage(`${$t("assistant_show_me_how")}: ${what}`, true);

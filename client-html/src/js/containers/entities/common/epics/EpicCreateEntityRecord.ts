/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import $t from '@t';
import { Epic } from "redux-observable";
import { clearActionsQueue, showMessage } from '../../../../common/actions';
import { processNotesAsyncQueue } from "../../../../common/components/form/notes/utils";
import { Create, Request } from "../../../../common/epics/EpicUtils";
import history from '../../../../constants/History';
import { EntityName } from "../../../../model/entities/common";
import { isGippslandPilot } from '../../../dashboard/pilot';
import { isStudentCreationRequest } from '../../contacts/utils/studentEditor';
import { pilotStudentCheckoutLink, pilotStudentRecordLink } from '../../contacts/utils/studentEnrolment';
import { CREATE_ENTITY_RECORD_REQUEST } from "../actions";
import { createEntityItem, createEntityItemByIdErrorHandler } from "../entityItemsService";
import { getListRecordAfterCreateActions } from "../utils";

interface CreateResult {
  response: unknown;
  studentDraft?: typeof history.location;
  isStudent: boolean;
}

const stillOnStudentDraft = (draft: typeof history.location) => {
  const current = history.location;
  return draft.key === current.key && isStudentCreationRequest(current.pathname, current.search);
};

const request: Request<CreateResult, { item: any, entity: EntityName, enrolAfterCreate?: boolean }> = {
  type: CREATE_ENTITY_RECORD_REQUEST,
  getData: async ({ item, entity }) => {
    const draft = history.location;
    const studentDraft = entity === 'Contact' && isGippslandPilot()
      && isStudentCreationRequest(draft.pathname, draft.search) ? draft : undefined;
    const isStudent = Boolean(studentDraft && item?.student && !item.isCompany);
    const submitted = studentDraft ? { ...item, student: item.student && { ...item.student } } : item;
    return { response: await createEntityItem(entity, submitted), studentDraft, isStudent };
  },
  retrieveData: async (_payload, state, created) => {
    // New Student drafts cannot have notes or other queued child edits.
    if (!created.studentDraft) {
      await processNotesAsyncQueue(state.actionsQueue.queuedActions);
    }
    return created;
  },
  processData: ({ response, studentDraft, isStudent }, state, { entity, enrolAfterCreate }) => {
    if (studentDraft && !stillOnStudentDraft(studentDraft)) {
      return isStudent ? [showMessage({ success: true, message: $t('student_editor_saved') })] : [];
    }

    if (isStudent) {
      const id = Array.isArray(response) && response.length === 1 ? response[0] : undefined;
      const recordHref = pilotStudentRecordLink(id);
      const canEnrol = state.access.ENROLMENT_CREATE === true;
      const checkoutHref = enrolAfterCreate && canEnrol && pilotStudentCheckoutLink(id);
      const warning = !recordHref ? 'student_editor_saved_missing_id'
        : enrolAfterCreate && !canEnrol ? 'student_editor_saved_enrol_unavailable' : undefined;

      history.replace(checkoutHref || recordHref || '/contact?filter=@Students');
      const actions = [clearActionsQueue(), ...getListRecordAfterCreateActions(entity, { executeQueuedActions: false })];
      return warning ? [...actions, showMessage({ message: $t(warning), persist: true })] : actions;
    }

    history.push({
      pathname: history.location.pathname.replace('/new', ''),
      search:  history.location.search
    });
    const actions = getListRecordAfterCreateActions(entity, { executeQueuedActions: !studentDraft });
    return studentDraft ? [clearActionsQueue(), ...actions] : actions;
  },
  processError: (response, { item, entity }) => createEntityItemByIdErrorHandler(response, entity, item)
};

export const EpicCreateEntityRecord: Epic = Create(request);

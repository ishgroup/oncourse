/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { StateObservable } from 'redux-observable';
import { lastValueFrom, of, Subject, toArray } from 'rxjs';
import { clearActionsQueue } from '../../../js/common/actions';
import { processNotesAsyncQueue } from '../../../js/common/components/form/notes/utils';
import history from '../../../js/constants/History';
import { isGippslandPilot } from '../../../js/containers/dashboard/pilot';
import { createEntityRecord } from '../../../js/containers/entities/common/actions';
import { EpicCreateEntityRecord } from '../../../js/containers/entities/common/epics/EpicCreateEntityRecord';
import { createEntityItem, createEntityItemByIdErrorHandler } from '../../../js/containers/entities/common/entityItemsService';
import { getListRecordAfterCreateActions } from '../../../js/containers/entities/common/utils';

jest.mock('@t', () => ({ __esModule: true, default: key => key }));
jest.mock('../../../js/common/api/fetch-errors-handlers/FetchErrorHandler', () => () => []);
jest.mock('../../../js/constants/History', () => ({
  __esModule: true,
  default: jest.requireActual('history').createMemoryHistory()
}));
jest.mock('../../../js/containers/dashboard/pilot', () => ({ isGippslandPilot: jest.fn() }));
jest.mock('../../../js/common/components/form/notes/utils', () => ({ processNotesAsyncQueue: jest.fn() }));
jest.mock('../../../js/containers/entities/common/entityItemsService', () => ({
  createEntityItem: jest.fn(), createEntityItemByIdErrorHandler: jest.fn()
}));
jest.mock('../../../js/containers/entities/common/utils', () => ({ getListRecordAfterCreateActions: jest.fn() }));

const savedId = 347;
const draftUrl = '/contact/new?student=1';
const nativeSuccess = { type: 'native-create-success' };
const nativeValidation = { type: 'native-create-validation' };
const item = { firstName: 'Taylor', lastName: 'Demo', student: { education: [] } };
const queuedActions = [{ entity: 'Note' }, { entity: 'CourseClassTutor' }];
const createItem = jest.mocked(createEntityItem);
const createError = jest.mocked(createEntityItemByIdErrorHandler);
const getSuccessActions = jest.mocked(getListRecordAfterCreateActions);

const runCreate = (enrolAfterCreate = false, permission = true, contact = item) => {
  const state = new StateObservable(new Subject(), {
    access: { ENROLMENT_CREATE: permission }, actionsQueue: { queuedActions }
  });
  const action = createEntityRecord(contact, 'Contact', enrolAfterCreate);
  return lastValueFrom(EpicCreateEntityRecord(of(action), state, {}).pipe(toArray()));
};

const currentUrl = () => history.location.pathname + history.location.search;

beforeEach(() => {
  jest.clearAllMocks();
  history.push(draftUrl);
  jest.mocked(isGippslandPilot).mockReturnValue(true);
  createItem.mockResolvedValue([savedId]);
  createError.mockReturnValue([nativeValidation]);
  getSuccessActions.mockReturnValue([nativeSuccess]);
});

it('opens the exact Student returned by the native Contact POST without running unrelated queued writes', async () => {
  const actions = await runCreate();

  expect(currentUrl()).toBe(`/contact/${savedId}?filter=@Students`);
  expect(createItem).toHaveBeenCalledTimes(1);
  expect(createItem).toHaveBeenCalledWith('Contact', item);
  expect(processNotesAsyncQueue).not.toHaveBeenCalled();
  expect(getSuccessActions).toHaveBeenCalledWith('Contact', { executeQueuedActions: false });
  expect(actions).toContainEqual(clearActionsQueue());
  expect(actions).toContain(nativeSuccess);
});

it('opens guided enrolment for the new Student while enrolment permission is granted', async () => {
  await runCreate(true);

  expect(currentUrl()).toBe(`/checkout?guided=1&studentId=${savedId}`);
});

it('opens the saved Student if enrolment permission was withdrawn during save', async () => {
  const actions = await runCreate(true, false);

  expect(currentUrl()).toBe(`/contact/${savedId}?filter=@Students`);
  expect(actions).toContainEqual(expect.objectContaining({
    payload: expect.objectContaining({ message: 'student_editor_saved_enrol_unavailable' })
  }));
});

it('keeps native validation and does not carry enrol intent into a later plain Save', async () => {
  const failure = { status: 400, data: { propertyName: 'lastName' } };
  createItem.mockRejectedValueOnce(failure);

  const actions = await runCreate(true);

  expect(currentUrl()).toBe(draftUrl);
  expect(createError).toHaveBeenCalledWith(failure, 'Contact', item);
  expect(actions).toContain(nativeValidation);

  await runCreate();
  expect(currentUrl()).toBe(`/contact/${savedId}?filter=@Students`);
});

it('does not guess which Student to open when the Contact response has no unique ID', async () => {
  createItem.mockResolvedValueOnce([savedId, savedId + 1]);

  const actions = await runCreate(true);

  expect(currentUrl()).toBe('/contact?filter=@Students');
  expect(actions).toContainEqual(expect.objectContaining({
    payload: expect.objectContaining({ message: 'student_editor_saved_missing_id' })
  }));
});

it('does not redirect or reset another screen when a Student save completes after leaving the draft', async () => {
  createItem.mockImplementationOnce(async () => {
    history.push('/course/22');
    return [savedId];
  });

  const actions = await runCreate(true);

  expect(currentUrl()).toBe('/course/22');
  expect(actions).not.toContainEqual(clearActionsQueue());
  expect(processNotesAsyncQueue).not.toHaveBeenCalled();
  expect(getSuccessActions).not.toHaveBeenCalled();
});

it('retains native creation and queue processing outside the Gippsland Student workflow', async () => {
  jest.mocked(isGippslandPilot).mockReturnValue(false);

  await runCreate();

  expect(currentUrl()).toBe('/contact?student=1');
  expect(processNotesAsyncQueue).toHaveBeenCalledWith(queuedActions);
  expect(getSuccessActions).toHaveBeenCalledWith('Contact', { executeQueuedActions: true });
});

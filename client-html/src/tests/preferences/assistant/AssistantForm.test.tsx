/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  fireEvent, render, screen, waitFor, within
} from '@testing-library/react';
import * as React from 'react';
import Assistant from '../../../js/containers/preferences/containers/assistant/Assistant';
import { GET_PREFERENCES_FULFILLED } from '../../../js/containers/preferences/actions';
import { preferencesFormRole } from '../../../js/containers/preferences/containers/FormContainer';
import TestStore from '../../../js/constants/Store';
import {
  AssistantAdminOnly, AssistantEnabled, AssistantStudentDataAllowed, Categories
} from '../../../js/model/preferences';
import { dashedCase } from '../../common/utils';
import { mockedAPI, TestEntry } from '../../TestEntry';

const formValues = (enabled: boolean, adminOnly: boolean, studentDataAllowed: boolean) => dashedCase({
  [AssistantEnabled.uniqueKey]: enabled,
  [AssistantAdminOnly.uniqueKey]: adminOnly,
  [AssistantStudentDataAllowed.uniqueKey]: studentDataAllowed
});

const renderAssistant = async (state: object = {}) => {
  render(
    <TestEntry state={state}>
      <Assistant />
    </TestEntry>
  );

  // the mocked server has the defaults: disabled, admins only, no student data
  await waitFor(() => expect(screen.getByRole(preferencesFormRole)).toHaveFormValues(formValues(false, true, false)));
};

const assistantKeys = [AssistantEnabled.uniqueKey, AssistantAdminOnly.uniqueKey, AssistantStudentDataAllowed.uniqueKey];

let savedPreferences: { [key: string]: string };

beforeEach(() => {
  savedPreferences = Object.fromEntries(assistantKeys.map(key => [key, mockedAPI.db.preference[key]]));
});

// the store is shared between tests, so put the mocked server settings into it as well
const dispatchSettings = () => TestStore.dispatch({
  type: GET_PREFERENCES_FULFILLED,
  payload: { category: Categories.assistant, preferences: mockedAPI.db.getPreferences(assistantKeys) }
});

afterEach(() => {
  Object.assign(mockedAPI.db.preference, savedPreferences);
  dispatchSettings();
});

// a setting that was never saved comes without a value
const removeSettings = () => {
  assistantKeys.forEach(key => delete mockedAPI.db.preference[key]);
  dispatchSettings();
};

describe('Assistant preferences form', () => {
  it('shows the assistant settings', async () => {
    await renderAssistant();

    expect(screen.getAllByText('onCourse Assistant').length).toBeGreaterThan(0);
    expect(screen.getByLabelText('Enable onCourse Assistant')).not.toBeChecked();
    expect(screen.getByText('Shows the Ask onCourse AI button to permitted users')).toBeInTheDocument();
    expect(screen.getByLabelText('Available to')).toBeChecked();
    expect(screen.getByText('Users with the Admin toggle on')).toBeInTheDocument();
    expect(screen.getByText('Pilot')).toBeInTheDocument();
    expect(screen.getByLabelText('Allow student data to be sent to the AI model')).not.toBeChecked();
  });

  it('describes who can use the assistant when it is not limited to admins', async () => {
    await renderAssistant();

    fireEvent.click(screen.getByLabelText('Available to'));

    expect(screen.getByLabelText('Available to')).not.toBeChecked();
    expect(screen.getByText('All users whose role allows it in Security > User roles, within their existing permissions')).toBeInTheDocument();
    expect(screen.queryByText('Users with the Admin toggle on')).not.toBeInTheDocument();
  });

  it('saves changed settings', async () => {
    await renderAssistant();

    expect(screen.getByTestId('appbar-submit-button')).toBeDisabled();

    fireEvent.click(screen.getByLabelText('Enable onCourse Assistant'));
    fireEvent.click(screen.getByLabelText('Allow student data to be sent to the AI model'));
    fireEvent.click(screen.getByTestId('appbar-submit-button'));

    await waitFor(() => expect(mockedAPI.db.preference[AssistantEnabled.uniqueKey]).toBe('true'));
    expect(mockedAPI.db.preference[AssistantStudentDataAllowed.uniqueKey]).toBe('true');
    expect(mockedAPI.db.preference[AssistantAdminOnly.uniqueKey]).toBe('true');
  });

  it('shows the defaults for settings without a value', async () => {
    removeSettings();

    await renderAssistant();

    expect(screen.getByLabelText('Enable onCourse Assistant')).not.toBeChecked();
    expect(screen.getByLabelText('Available to')).toBeChecked();
    expect(screen.getByText('Users with the Admin toggle on')).toBeInTheDocument();
    expect(screen.getByLabelText('Allow student data to be sent to the AI model')).not.toBeChecked();
    expect(screen.getByTestId('appbar-submit-button')).toBeDisabled();
  });

  it('keeps the assistant for admins only when saving settings without a value', async () => {
    removeSettings();

    await renderAssistant();

    fireEvent.click(screen.getByLabelText('Enable onCourse Assistant'));
    fireEvent.click(screen.getByTestId('appbar-submit-button'));

    await waitFor(() => expect(mockedAPI.db.preference[AssistantEnabled.uniqueKey]).toBe('true'));
    expect(mockedAPI.db.preference[AssistantAdminOnly.uniqueKey]).toBe('true');
    expect(mockedAPI.db.preference[AssistantStudentDataAllowed.uniqueKey]).toBe('false');
  });
});

describe('Assistant usage in the preferences', () => {
  const USAGE_URL = '/v1/assistant/usage';

  const usageRequests = () => mockedAPI.api.history.get.filter(request => request.url === USAGE_URL);

  beforeEach(() => {
    mockedAPI.api.resetHistory();
  });

  it('shows admins this month and last month', async () => {
    await renderAssistant({ systemUser: { admin: true } });

    const usage = await screen.findByRole('region', { name: 'Usage' });
    const rows = within(usage).getAllByRole('row');
    expect(rows[0]).toHaveTextContent('This month');
    expect(rows[0]).toHaveTextContent('Last month');
    expect(within(usage).getByRole('rowheader', { name: 'Replies' }).closest('tr')).toHaveTextContent('Replies1200');
    expect(within(usage).getByRole('rowheader', { name: 'Input tokens' }).closest('tr')).toHaveTextContent('620,0000');
    expect(within(usage).getByRole('rowheader', { name: 'Estimated cost' }).closest('tr')).toHaveTextContent('US$2.46US$0.00');
    expect(within(usage).getByRole('rowheader', { name: 'Rated helpful' }).closest('tr')).toHaveTextContent('90');
    expect(within(usage).getByText('Active users this week: 3')).toBeInTheDocument();
    expect(usageRequests().length).toBe(1);
  });

  it('is not shown to users without the Admin toggle', async () => {
    await renderAssistant({ systemUser: { admin: false } });

    expect(screen.queryByRole('region', { name: 'Usage' })).not.toBeInTheDocument();
    expect(usageRequests()).toEqual([]);
  });
});

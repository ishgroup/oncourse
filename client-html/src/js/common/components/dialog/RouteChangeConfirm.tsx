/*
 * Copyright ish group pty ltd 2023.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import ErrorOutline from '@mui/icons-material/ErrorOutlineOutlined';
import Button from '@mui/material/Button';
import $t from '@t';
import { ShowConfirmCaller } from 'ish-ui';
import * as React from 'react';
import { useEffect } from 'react';
import { connect } from 'react-redux';
import { useBlocker, useNavigate } from 'react-router-dom';
import { Dispatch } from 'redux';
import { isInvalid, submit } from 'redux-form';
import { setUnsavedChangesGuarded } from '../../../constants/Navigation';
import { State } from '../../../reducers/state';
import { closeConfirm, setNextLocation, showConfirm } from '../../actions';

interface Props {
  when: boolean;
  form: string;
  submitForm?: (form: string) => void;
  message?: string;
  showConfirm?: ShowConfirmCaller;
  closeConfirm?: () => void;
  setNextLocation?: (nextLocation: string) => void;
  isInvalid?: boolean;
  isOpened?: boolean;
  nextLocation?: string;
}

const RouteChangeConfirm = (
  {
    nextLocation,
    when,
    isOpened,
    closeConfirm,
    submitForm,
    form,
    isInvalid,
    showConfirm,
    setNextLocation,
    message = "You have unsaved changes. Do you want to leave this page and discard them?"
  }: Props
) => {

  const navigate = useNavigate();

  const blocker = useBlocker(({ currentLocation, nextLocation: nextLocationCurrent }) =>
    when && nextLocationCurrent.pathname !== currentLocation.pathname);

  // another query of the same path isn't blocked: whoever opens one checks this first
  useEffect(() => {
    setUnsavedChangesGuarded(form, when);
    return () => setUnsavedChangesGuarded(form, false);
  }, [form, when]);

  function onCancel() {
    if (blocker.state === "blocked") {
      blocker.reset();
    }
    setNextLocation("");
  }

  function navigateToNextLocation(navigateTo) {
    if (blocker.state === "blocked") {
      blocker.proceed();
    } else {
      navigate(navigateTo);
    }
    if (isOpened) {
      closeConfirm();
    }
    setNextLocation("");
  }

  useEffect(() => {
    if (blocker.state !== "blocked") {
      return;
    }

    const nextLocationCurrent = blocker.location;

    const confirmButton = (
      <Button
        classes={{
          disabled: "saveButtonEditViewDisabled"
        }}
        startIcon={isInvalid && <ErrorOutline color="error"/>}
        variant="contained"
        color="primary"
        disabled={isInvalid}
        onClick={() => {
          submitForm(form);
          closeConfirm();
        }}
      >
        {$t('save')}
      </Button>
    );

    // with its query, e.g. the prefilled screen a link of the onCourse Assistant opens
    const next = `${nextLocationCurrent.pathname}${nextLocationCurrent.search || ""}`;
    setNextLocation(next);

    showConfirm(
      {
        onCancel,
        onCancelCustom: () => navigateToNextLocation(next),
        confirmMessage: message,
        cancelButtonText: "DISCARD CHANGES",
        confirmCustomComponent: confirmButton
      }
    );
  }, [blocker.state, blocker.location]);

  useEffect(() => {
    if (nextLocation && !when) {
      navigateToNextLocation(nextLocation);
    }
  }, [
    when,
    isInvalid,
    submitForm,
    form,
    closeConfirm,
    nextLocation,
    setNextLocation
  ]);

  return null;
};

const mapStateToProps = (state: State, ownProps) => ({
  isInvalid: isInvalid(ownProps.form)(state),
  isOpened: state.confirm.open,
  nextLocation: state.nextLocation
});

const mapDispatchToProps = (dispatch: Dispatch<any>) => ({
  showConfirm: state => dispatch(showConfirm(state)),
  submitForm: (form: string) => dispatch(submit(form)),
  closeConfirm: () => dispatch(closeConfirm()),
  setNextLocation: (nextLocation: string) => dispatch(setNextLocation(nextLocation)),
});

export default connect(mapStateToProps, mapDispatchToProps)(RouteChangeConfirm) as React.ComponentType<
  Props
>;

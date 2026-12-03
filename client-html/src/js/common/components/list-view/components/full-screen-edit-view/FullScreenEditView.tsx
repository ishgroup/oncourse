/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import AppBar from '@mui/material/AppBar';
import Button from '@mui/material/Button';
import Dialog from '@mui/material/Dialog';
import Slide from '@mui/material/Slide';
import Typography from '@mui/material/Typography';
import { TransitionProps } from '@mui/material/transitions';
import $t from '@t';
import clsx from 'clsx';
import { AppBarHelpMenu } from 'ish-ui';
import React from 'react';
import { connect } from 'react-redux';
import { withRouter } from 'react-router-dom';
import { getFormInitialValues, getFormSubmitErrors, getFormSyncErrors, getFormValues, reduxForm, touch } from 'redux-form';
import { withStyles } from 'tss-react/mui';
import { APPLICATION_THEME_STORAGE_NAME, TAB_LIST_SCROLL_TARGET_ID } from '../../../../../constants/Config';
import { PilotHomeLink } from '../../../../../containers/dashboard/components/pilot/PilotHomeLink';
import { classCodeErrorKey } from '../../../../../containers/entities/courseClasses/utils/classCreationValidation';
import { ClassCreationStep, EditViewContainerProps } from '../../../../../model/common/ListView';
import { State } from '../../../../../reducers/state';
import { getSingleEntityDisplayName } from '../../../../utils/getEntityDisplayName';
import { LSGetItem } from '../../../../utils/storage';
import FormSubmitButton from '../../../form/FormSubmitButton';
import { pushGTMEvent } from '../../../google-tag-manager/actions';
import LoadingIndicator from '../../../progress/LoadingIndicator';
import FullScreenStickyHeader from './FullScreenStickyHeader';

const styles = (theme, p, classes) => ({
  header: {
    height: "64px",
    display: "flex",
    justifyContent: "space-between",
    flexDirection: "row",
    alignItems: "center",
    padding: theme.spacing(0, 3),
    background: theme.appBar.header.background,
    color: theme.appBar.header.color,
    [`& .${classes.submitButtonAlternate}`]: {
      background: `${theme.appBar.headerAlternate.color}`,
      color: `${theme.appBar.headerAlternate.background}`,
    },
    [`& .${classes.closeButtonAlternate}`]: {
      color: `${theme.appBar.headerAlternate.color}`
    }
  },
  root: {
    marginTop: theme.spacing(8),
    height: `calc(100vh - ${theme.spacing(8)})`,
    overflow: 'hidden'
  },
  fullEditViewBackground: {
    background: theme.appBar.header.background,
  },
  headerAlternate: {
    background: `${theme.appBar.headerAlternate.background}`,
    color: `${theme.appBar.headerAlternate.color}`,
    [`& .${classes.actionsWrapper} svg`]: {
      color: `${theme.appBar.headerAlternate.color}`,
    }
  },
  actionsWrapper: {
    display: "inline-block"
  },
  pilotHeader: {
    background: theme.palette.background.paper,
    color: theme.palette.text.primary,
    borderBottom: `1px solid ${theme.palette.divider}`,
    padding: theme.spacing(0, 2),
    gap: theme.spacing(1),
    [theme.breakpoints.up('sm')]: {
      padding: theme.spacing(0, 3)
    }
  },
  pilotTitle: {
    display: 'flex',
    alignItems: 'center',
    gap: theme.spacing(1),
    minWidth: 0,
    fontWeight: 700,
    letterSpacing: '-0.02em'
  },
  submitButtonAlternate: {
  },
  closeButtonAlternate: {},
  titleWrapper: {}
});

const Transition = React.forwardRef<unknown, TransitionProps>((props, ref) => (
  <Slide direction="up" ref={ref} {...props as any} />
));

const STUDENT_ENROL_SUBMIT = 'saveStudentAndEnrol';

class FullScreenEditViewBase extends React.PureComponent<EditViewContainerProps, any> {
  private readonly formElement = React.createRef<HTMLFormElement>();

  state = {
    hasScrolling: false,
    creationStep: 'details' as ClassCreationStep,
    standardClassForm: false,
    detailsAttempted: false
  };

  componentDidUpdate(prevProps) {
    const {
      pending, dispatch, rootEntity, fullScreenEditView, creatingNew, pilotEditor
    } = this.props;

    if (pilotEditor === 'class' && ((prevProps.fullScreenEditView && !fullScreenEditView) || (prevProps.creatingNew && !creatingNew))) {
      this.setState({ creationStep: 'details', standardClassForm: false, detailsAttempted: false });
    }

    if (window.performance.getEntriesByName("EditViewStart").length && prevProps.pending && !pending) {
      window.performance.mark("EditViewEnd");
      window.performance.measure("EditView", "EditViewStart", "EditViewEnd");
      dispatch(
        pushGTMEvent("timing", `${rootEntity}EditView`, window.performance.getEntriesByName("EditView")[0].duration)
      );
      window.performance.clearMarks("EditViewStart");
      window.performance.clearMarks("EditViewEnd");
      window.performance.clearMeasures("EditView");
    }
  }

  updateTitle = (title: string) => {
    const { fullScreenEditView, customTableModel, rootEntity,  } = this.props;

    if (fullScreenEditView && title) {
      document.title = `${getSingleEntityDisplayName(customTableModel || rootEntity)} (${title})`;
    }
  };

  resetScroll = () => {
    this.setState({
      hasScrolling: false
    });
  };

  setCreationStep = (creationStep: ClassCreationStep) => {
    this.setState({ creationStep });
  };

  useStandardClassForm = () => {
    this.setState({ standardClassForm: true });
  };

  continueClassCreation = () => {
    const { dispatch, form, values } = this.props;
    if (this.state.creationStep === 'details') {
      const field = !values?.courseId ? 'courseId' : classCodeErrorKey(values?.code) ? 'code' : undefined;
      if (field) {
        this.setState({ detailsAttempted: true });
        dispatch(touch(form, field));
        this.formElement.current?.querySelector<HTMLElement>(`[name="${field}"]`)?.focus();
        return;
      }
      this.setCreationStep('setup');
    } else {
      this.setCreationStep('review');
    }
  };

  onHomeNavigate = (event: React.MouseEvent<HTMLAnchorElement>) => {
    const { creatingNew, dirty, onPilotHome, pilotEditor, showConfirm } = this.props;
    if (!onPilotHome || event.button !== 0) return;
    event.preventDefault();
    if (dirty || creatingNew) {
      showConfirm({
        confirmMessage: $t(pilotEditor === 'student' ? 'student_editor_leave_prompt' : 'class_editor_leave_prompt'),
        confirmButtonText: $t('class_editor_leave_discard'),
        onConfirm: onPilotHome
      });
    } else {
      onPilotHome();
    }
  };

  onCloseClick = () => {
    const {
      toogleFullScreenEditView, dirty, creatingNew, showConfirm, reset
    } = this.props;

    if (dirty || creatingNew) {
      showConfirm({
        onConfirm: () => {
          reset();
          toogleFullScreenEditView(false);
          this.resetScroll();
        }
      });
    } else {
      toogleFullScreenEditView(false);
      this.resetScroll();
    }
  };

  get canSaveAndEnrol() {
    const { pilotEditor, creatingNew, canEnrolStudent, onStudentEnrolSubmit, values } = this.props;
    return pilotEditor === 'student' && creatingNew && canEnrolStudent && Boolean(onStudentEnrolSubmit)
      && Boolean(values?.student) && !values.isCompany;
  }

  submitNativeForm = (event: React.FormEvent<HTMLFormElement>) => {
    const { handleSubmit, onStudentEnrolSubmit, pending, submitting, asyncValidating, disabledSubmitCondition } = this.props;
    const submitter = (event.nativeEvent as SubmitEvent).submitter;
    if (submitter?.getAttribute('name') !== STUDENT_ENROL_SUBMIT) {
      handleSubmit(event);
      return;
    }

    event.preventDefault();
    if (this.canSaveAndEnrol && !pending && !submitting && !asyncValidating && !disabledSubmitCondition) {
      handleSubmit(onStudentEnrolSubmit)(event);
    }
  };

  onScroll = e => {
    if (e.target.scrollTop > 0 && !this.state.hasScrolling) {
      this.setState({
        hasScrolling: true
      });
    }
    if (e.target.scrollTop <= 0 && this.state.hasScrolling) {
      this.setState({
        hasScrolling: false
      });
    }
  };

  render() {
    const {
      fullScreenEditView,
      classes,
      EditViewContent,
      dirty,
      invalid,
      creatingNew,
      values,
      dispatch,
      rootEntity,
      isNested,
      nameCondition,
      showConfirm,
      manualLink,
      submitSucceeded,
      syncErrors,
      toogleFullScreenEditView,
      form,
      asyncValidating,
      asyncValidate,
      disabledSubmitCondition,
      hideTitle,
      pilotEditor,
      onPilotHome,
      pending,
      submitting,
      submitErrors
    } = this.props;

    const noTabList = document.getElementById(TAB_LIST_SCROLL_TARGET_ID) === null;

    const { hasScrolling, creationStep, standardClassForm, detailsAttempted } = this.state;
    const useClassGuide = pilotEditor === 'class' && rootEntity === 'CourseClass' && creatingNew && !standardClassForm;
    const showNativeSave = !useClassGuide || creationStep === 'review';
    const studentBusy = pilotEditor === 'student' && Boolean(pending || submitting);
    const pilotTitle = pilotEditor === 'student' ? $t('student')
      : $t(creatingNew ? 'class' : 'class_workspace_edit_native');

    const title = values && (nameCondition ? nameCondition(values) : values.name);

    this.updateTitle(title);

    const isDarkTheme = LSGetItem(APPLICATION_THEME_STORAGE_NAME) === "dark";

    return (
      <Dialog
        fullScreen
        open={fullScreenEditView}
        slots={{ transition: Transition }}
        classes={{
          paper: classes.fullEditViewBackground
        }}
        disableEnforceFocus
      >
        <LoadingIndicator position="fixed" />
        <form ref={this.formElement} onSubmit={showNativeSave ? this.submitNativeForm : event => event.preventDefault()} autoComplete="off" noValidate>
          <AppBar
            elevation={0}
            className={clsx(
              classes.header,
              { [classes.headerAlternate]: hasScrolling && !pilotEditor, [classes.pilotHeader]: pilotEditor }
            )}
          >
            <div className={clsx("flex-fill", classes.titleWrapper, pilotEditor && classes.pilotTitle)}>
              {pilotEditor ? (
                <>
                  {onPilotHome && <PilotHomeLink disabled={pending || submitting || Boolean(asyncValidating)} onNavigate={this.onHomeNavigate} />}
                  <Typography component="span" variant="subtitle1" noWrap sx={{ display: { xs: 'none', sm: 'block' }, fontWeight: 700 }}>
                    {pilotTitle}
                  </Typography>
                </>
              ) : !hideTitle && (
                <FullScreenStickyHeader title={title} customStuck={hasScrolling} twoColumn disableInteraction />
              )}
            </div>
            <div>
              <div className={classes.actionsWrapper}>
                {manualLink && (
                  <AppBarHelpMenu
                    created={values ? new Date(values.createdOn) : null}
                    modified={values ? new Date(values.modifiedOn) : null}
                    auditsUrl={rootEntity !== "Audit" && `audit?search=~"${rootEntity}" and entityId in (${values ? values.id : 0})`}
                    manualUrl={manualLink}
                  />
                )}
              </div>
              <Button
                onClick={this.onCloseClick}
                className={clsx("closeAppBarButton", hasScrolling && !pilotEditor && classes.closeButtonAlternate)}
              >
                {$t('close')}
              </Button>
              {useClassGuide && creationStep !== 'details' && (
                <Button type="button" onClick={() => this.setCreationStep(creationStep === 'review' ? 'setup' : 'details')}>
                  {$t('class_creation_back')}
                </Button>
              )}
              {showNativeSave ? (
                <FormSubmitButton
                  disabled={Boolean(asyncValidating) || studentBusy || (!creatingNew && !dirty) || disabledSubmitCondition}
                  invalid={invalid}
                  fab
                  className={isDarkTheme && classes.submitButtonAlternate}
                />
              ) : (
                <Button type="button" variant="contained" color="secondary" disabled={!values || Boolean(asyncValidating)} onClick={this.continueClassCreation}>
                  {$t('class_creation_continue')}
                </Button>
              )}
            </div>
          </AppBar>
          <div
            className={clsx(classes.root, noTabList && "overflow-y-auto", !hideTitle && noTabList && "pt-1")}
            onScroll={noTabList ? this.onScroll : undefined}
          >
            <EditViewContent
              twoColumn
              onScroll={this.onScroll}
              asyncValidating={asyncValidating}
              asyncValidate={asyncValidate}
              syncErrors={syncErrors}
              submitSucceeded={submitSucceeded}
              invalid={invalid}
              onCloseClick={this.onCloseClick}
              manualLink={manualLink}
              rootEntity={rootEntity}
              isNested={isNested}
              form={form}
              isNew={creatingNew}
              values={values}
              dispatch={dispatch}
              dirty={dirty}
              showConfirm={showConfirm}
              toogleFullScreenEditView={toogleFullScreenEditView}
              pilotEditor={pilotEditor}
              studentCreateAction={this.canSaveAndEnrol ? (
                <FormSubmitButton
                  name={STUDENT_ENROL_SUBMIT}
                  text={$t('student_editor_save_and_enrol')}
                  disabled={Boolean(asyncValidating) || studentBusy || disabledSubmitCondition}
                  invalid={invalid}
                  fab
                />
              ) : undefined}
              classCreationGuide={useClassGuide ? {
                step: creationStep,
                showDetailsErrors: detailsAttempted && (!values?.courseId || Boolean(classCodeErrorKey(values?.code))),
                submitErrors,
                onStepChange: this.setCreationStep,
                onUseStandardForm: this.useStandardClassForm
              } : undefined}
            />
          </div>
        </form>
      </Dialog>
    );
  }
}

const mapStateToProps = (state: State, props: EditViewContainerProps) => {
  const pilotEditor = props.getPilotEditor?.(getFormInitialValues(props.form)(state), props.creatingNew);
  return {
    values: getFormValues(props.form)(state),
    syncErrors: getFormSyncErrors(props.form)(state),
    pilotEditor,
    canEnrolStudent: pilotEditor === 'student' && state.access.ENROLMENT_CREATE === true,
    submitErrors: pilotEditor === 'class' ? getFormSubmitErrors(props.form)(state) : undefined,
    pending: state.fetch.pending
  };
};

export default reduxForm<any, EditViewContainerProps>({
  destroyOnUnmount: false
})(
  connect(mapStateToProps, null)(withStyles(withRouter(FullScreenEditViewBase as any), styles))
);

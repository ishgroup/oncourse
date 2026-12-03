/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { Contact } from '@api/model';
import PersonAddAltRounded from '@mui/icons-material/PersonAddAltRounded';
import { Box, Button, Paper, Stack, Typography } from '@mui/material';
import $t from '@t';
import { formatCurrency, useAppTheme } from 'ish-ui';
import React, { useMemo, useState } from 'react';
import { Link as RouterLink } from 'react-router-dom';
import AvailabilityFormComponent
  from '../../../../common/components/form/availabilityComponent/AvailabilityFormComponent';
import OwnApiNotes from '../../../../common/components/form/notes/OwnApiNotes';
import TabsList, { TabsListItem } from '../../../../common/components/navigation/TabsList';
import { GippslandAdminTheme } from '../../../../common/styles/GippslandAdminTheme';
import { pilotActionSx, pilotColors, pilotHeroSx, pilotTitleSx } from '../../../../common/styles/workspaceStyles';
import { useAppSelector } from '../../../../common/utils/hooks';
import { EditViewProps } from '../../../../model/common/ListView';
import { getContactFullName } from '../utils';
import { pilotStudentCheckoutLink } from '../utils/studentEnrolment';
import ContactsDetails from './ContactDetails';
import ContactsDocuments from './ContactsDocuments';
import ContactsEducation from './ContactsEducation';
import ContactsFinancial from './ContactsFinancial';
import ContactsGeneral from './ContactsGeneral';
import ContactsMessages from './ContactsMessages';
import ContactsResume from './ContactsResume';
import ContactsTutor from './ContactsTutor';
import ContactsVET from './ContactsVET';

const studentItems: TabsListItem[] = [
  {
    label: "VET",
    type: "VET",
    component: props => <ContactsVET {...props} />,
    expandable: true
  },
  {
    label: "Education",
    component: props => <ContactsEducation {...props} />,
    expandable: true
  }
];

const tutorItems: TabsListItem[] = [
  {
    label: "Tutor",
    component: props => <ContactsTutor {...props} />,
    expandable: true
  },
  {
    label: "Resume",
    component: props => <ContactsResume {...props} />,
    expandable: true
  },
];

const items: TabsListItem[] = [
  {
    label: "General",
    component: props => <ContactsGeneral {...props} />
  },
  {
    label: "Contact",
    component: props => <ContactsDetails {...props} showRequiredHints />,
    expandable: true
  },
  {
    label: "Financial",
    component: props => <ContactsFinancial {...props} />,
    expandable: true
  },
  {
    label: "Messages",
    component: props => <ContactsMessages {...props} />
  },
  {
    label: "Notes",
    component: props => <OwnApiNotes {...props} className="pl-3 pr-3" />
  },
  {
    label: "Documents",
    component: props => <ContactsDocuments {...props} />
  },
  {
    label: "Availability Rules",
    component: props => <AvailabilityFormComponent {...props} />
  }
];

interface Props {
  classes?: any;
  sidebarWidth?: number;
}

const ContactEditView = (props: Partial<EditViewProps<Contact>> & Props) => {
  const {
    isNew,
    isNested,
    values,
    classes,
    dispatch,
    dirty,
    form,
    rootEntity,
    twoColumn,
    showConfirm,
    manualLink,
    invalid,
    syncErrors,
    onScroll,
    sidebarWidth,
    pilotEditor,
    studentCreateAction
  } = props;

  const [isStudent, setIsStudent] = useState(false);
  const [isTutor, setIsTutor] = useState(false);
  const [isCompany, setIsCompany] = useState(false);
  const [usiUpdateLocked, setUsiUpdateLocked] = useState(true);

  const hideAUSReporting = useAppSelector(state => state.location.countryCode !== 'AU');
  const currencySymbol = useAppSelector(state => state.location.currency.shortCurrencySymbol);
  const canEnrol = useAppSelector(state => state.access.ENROLMENT_CREATE === true);

  const theme = useAppTheme();
  const pilotStudent = pilotEditor === 'student' && !isNested;
  const studentName = pilotStudent && values
    ? [values.title?.trim(), getContactFullName(values)?.trim()].filter(Boolean).join(' ')
    : undefined;
  const studentNumber = values?.student?.studentNumber;
  const enrolHref = pilotStudent && !isNew && canEnrol && values?.student && !values.isCompany
    ? pilotStudentCheckoutLink(values.id) : undefined;

  const getActiveItems = () => {
    let activeItems = [...items];

    let totalOwing = 0;
    if (values.financialData && values.financialData.length > 0) {
      values.financialData.forEach(fd => {
        totalOwing += fd.owing;
      });
    }

    activeItems[activeItems.findIndex(i => i.label === "Financial")].labelAdornment = twoColumn ? (
          <span className="money centeredFlex">
            {`(Owing ${formatCurrency(totalOwing, currencySymbol)})`}
          </span>
        ) : null;

    if (isStudent) {
      activeItems = [...activeItems, ...studentItems.filter(i => i.label === 'VET' ? !hideAUSReporting : true)];
    }

    if (isTutor) {
      activeItems = [...activeItems, ...tutorItems];
    }

    return activeItems;
  };

  const usiLocked = useMemo(
    () => values && values.student && values.student.usiStatus === "Verified" && usiUpdateLocked,
    [values && values.student && values.student.usiStatus, usiUpdateLocked]
  );

  const editor = (
    <TabsList
      onParentScroll={onScroll}
      items={values ? getActiveItems() : []}
      newsOffset={twoColumn && !pilotStudent ? theme.spacing(6) : null}
      presentation={pilotStudent && values ? {
        navigationLabel: $t('student_editor_sections'),
        detailsLabel: $t('details'),
        header: (
          <Paper component="header" variant="outlined" sx={[pilotHeroSx, { mt: { xs: 1, sm: 2 } }]}>
            <Typography component="p" variant="caption" color="text.secondary" sx={{ mb: .75, fontWeight: 600 }}>
              {$t('students')}
            </Typography>
            <Stack direction="row" useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', gap: 1.5, justifyContent: 'space-between' }}>
              <Box sx={{ minWidth: 0 }}>
                <Typography component="h1" sx={pilotTitleSx}>
                  {isNew ? $t('student_editor_new') : studentName || $t('student_editor_record')}
                </Typography>
                {!isNew && Number.isSafeInteger(studentNumber) && studentNumber > 0 && (
                  <Typography variant="body2" color="text.secondary" sx={{ mt: .5 }}>
                    {$t('student_editor_number', [studentNumber])}
                  </Typography>
                )}
              </Box>
              {(isNew || enrolHref) && (
                <Stack direction="row" useFlexGap sx={{ alignItems: 'center', flexWrap: 'wrap', gap: 1.25 }}>
                  {isNew && (
                    <Typography component="span" variant="caption" sx={{
                      borderRadius: '999px', color: pilotColors.neutralText, bgcolor: pilotColors.neutralTint,
                      px: 1, py: .375, fontWeight: 600
                    }}>
                      {$t('draft')}
                    </Typography>
                  )}
                  {studentCreateAction}
                  {enrolHref && (
                    <Button component={RouterLink} to={enrolHref} target={dirty ? '_blank' : undefined}
                      rel={dirty ? 'noopener' : undefined} variant="contained" color="secondary"
                      startIcon={<PersonAddAltRounded />} sx={pilotActionSx}>
                      {$t('student_editor_enrol')}
                    </Button>
                  )}
                </Stack>
              )}
            </Stack>
          </Paper>
        )
      } : undefined}
      itemProps={{
        isNew,
        isNested,
        values,
        classes,
        dispatch,
        dirty,
        invalid,
        form,
        rootEntity,
        twoColumn,
        showConfirm,
        manualLink,
        isStudent,
        isTutor,
        isCompany,
        setIsStudent,
        setIsTutor,
        setIsCompany,
        usiLocked,
        setUsiUpdateLocked,
        syncErrors,
        onScroll,
        sidebarWidth,
        pilotStudent
      }}
    />
  );

  return <GippslandAdminTheme enabled={pilotStudent}>{editor}</GippslandAdminTheme>;
};

export default ContactEditView;

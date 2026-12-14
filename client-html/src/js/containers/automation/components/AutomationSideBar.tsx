/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { Location, useLocation, useNavigate } from 'react-router-dom';
import SideBarHeader from '../../../common/components/layout/side-bar-list/SideBarHeader';

const useStyles = makeAppStyles()(theme => ({
  root: {
    color: theme.palette.secondary.main,
    padding: theme.spacing(3),
    marginTop: theme.spacing(3)
  }
}));

const getSelected = (location: Location) => {
  switch (true) {
    case location.pathname.startsWith("/automation/script"):
      return 1;
    case location.pathname.startsWith("/automation/import-template"):
      return 2;
    case location.pathname.startsWith("/automation/export-template"):
      return 3;
    case location.pathname.startsWith("/automation/email-template"):
      return 4;
    case location.pathname.startsWith("/automation/pdf-background"):
      return 5;
    case location.pathname.startsWith("/automation/pdf-report"):
      return 6;
    case location.pathname.startsWith("/automation/integration"):
      return 7;
    default:
      return 0;
  }
};

const AutomationSideBar = () => {
  const navigate = useNavigate();
  const location = useLocation();

  const selectHandler = route => () => {
    navigate(route);
  };

  const selected = getSelected(location);

  const { classes } = useStyles();

  return (
    <div className={classes.root}>
      <SideBarHeader
        selected={selected === 1}
        label={$t('automations')}
        onClick={selectHandler("/automation/scripts")}
      />

      <SideBarHeader
        selected={selected === 2}
        label={$t('import_templates')}
        onClick={selectHandler("/automation/import-templates/")}
      />

      <SideBarHeader
        selected={selected === 3}
        label={$t('export_templates')}
        onClick={selectHandler("/automation/export-templates/")}
      />

      <SideBarHeader
        selected={selected === 4}
        label={$t('message_templates2')}
        onClick={selectHandler("/automation/email-templates/")}
      />

      <SideBarHeader
        selected={selected === 5}
        label={$t('pdf_backgrounds')}
        onClick={selectHandler("/automation/pdf-backgrounds/")}
      />

      <SideBarHeader
        selected={selected === 6}
        label={$t('pdf_reports')}
        onClick={selectHandler("/automation/pdf-reports/")}
      />

      <SideBarHeader
        selected={selected === 7}
        label={$t('integrations')}
        onClick={selectHandler("/automation/integrations")}
      />
    </div>
  );
};

export default AutomationSideBar;

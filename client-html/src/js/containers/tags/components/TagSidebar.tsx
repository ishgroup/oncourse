/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import $t from '@t';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { useLocation, useNavigate } from 'react-router-dom';
import SideBarHeader from '../../../common/components/layout/side-bar-list/SideBarHeader';

const useStyles = makeAppStyles()(theme => ({
  root: {
    color: theme.palette.secondary.main,
    padding: theme.spacing(3),
    marginTop: theme.spacing(3)
  }
}));

const getSelected = (pathname: string) => {
  switch (true) {
    case pathname.startsWith("/tags/tagGroup"):
      return 1;
    case pathname.startsWith("/tags/checklist"):
      return 2;
    default:
      return 0;
  }
};

const TagSidebar = () => {
  const { classes } = useStyles();
  const navigate = useNavigate();
  const location = useLocation();

  const selectHandler = route => () => {
    navigate(route);
  };

  const selected = getSelected(location.pathname);

  return (
    <div className={classes.root}>
      <SideBarHeader
        selected={selected === 1}
        label={$t('tag_groups')}
        onClick={selectHandler("/tags/tagGroups")}
      />

      <SideBarHeader
        selected={selected === 2}
        label={$t('checklists')}
        onClick={selectHandler("/tags/checklists")}
      />
    </div>
  );
};

export default TagSidebar;

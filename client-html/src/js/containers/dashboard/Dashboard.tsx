/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { PreferenceEnum } from '@api/model';
import { Grid } from '@mui/material';
import clsx from 'clsx';
import { AppTheme, ThemeValues } from 'ish-ui';
import React from 'react';
import { connect } from 'react-redux';
import { Dispatch } from 'redux';
import { withStyles } from 'tss-react/mui';
import { checkPermissions, getUserPreferences, setUserPreference, showConfirm } from '../../common/actions';
import { toggleSwipeableDrawer } from '../../common/components/layout/swipeable-sidebar/actions';
import { SWIPEABLE_SIDEBAR_WIDTH } from '../../common/components/layout/swipeable-sidebar/SwipeableSidebar';
import { VARIANTS } from '../../common/components/layout/swipeable-sidebar/utils';
import { LSGetItem, LSSetItem } from '../../common/utils/storage';
import { DASHBOARD_CATEGORY_WIDTH_KEY, DASHBOARD_THEME_KEY, SYSTEM_USER_TUTORIAL_SKIP, } from '../../constants/Config';
import { State } from '../../reducers/state';
import ActionBody from './components/action-body/ActionBody';
import DashboardHeader from './components/DashboardHeader';

const DASHBOARD_PREVIEW_HOST = "tafevic.cloud.oncourse.cc";
const DASHBOARD_LAYOUT_STORAGE_KEY = "dashboard-layout-preview";

export type DashboardLayout = "current" | "new";

const styles = (theme: AppTheme) =>
  ({
    container: {
      minWidth: "1024px",
      overflowX: "auto",
      overflowY: "hidden",
      marginLeft: "auto",
      transition: theme.transitions.create(["width"], {
        easing: theme.transitions.easing.sharp,
        duration: theme.transitions.duration.leavingScreen
      })
    },
    containerHeight: {
      height: "100vh"
    },
    previewContainer: {
      flexDirection: "column",
      flexWrap: "nowrap"
    },
    drawerOpenedContainer: {
      minWidth: `calc(1024px - ${SWIPEABLE_SIDEBAR_WIDTH}px)`,
      width: `calc(100% - ${SWIPEABLE_SIDEBAR_WIDTH}px)`,
      transition: theme.transitions.create(["width"], {
        easing: theme.transitions.easing.sharp,
        duration: theme.transitions.duration.leavingScreen
      })
    }
  });

export class Dashboard extends React.PureComponent<any, { layout: DashboardLayout }> {
  private readonly hasLayoutPreview = window.location.hostname === DASHBOARD_PREVIEW_HOST;

  state: { layout: DashboardLayout } = {
    layout: this.hasLayoutPreview && LSGetItem(DASHBOARD_LAYOUT_STORAGE_KEY) === "new" ? "new" : "current"
  };

  componentDidMount() {
    this.props.getDashboardPreferences();
    this.props.toggleSwipeableDrawer();
    this.props.checkPermissions();
  }

  handleLayoutChange = (layout: DashboardLayout) => {
    if (this.hasLayoutPreview) {
      this.setState({ layout });
      LSSetItem(DASHBOARD_LAYOUT_STORAGE_KEY, layout);
    }
  };

  render() {
    const {
      classes,
      preferences,
      setDashboardColumnWidth,
      setPreferencesTheme,
      upgradePlanLink,
      openConfirm,
      drawerOpened,
      dispatch,
      access
    } = this.props;
    const { layout } = this.state;
    const overviewLayout = this.hasLayoutPreview && layout === "new";

    return (
      <Grid
        container
        className={clsx(
          classes.container,
          { [classes.previewContainer]: overviewLayout },
          {
            [classes.drawerOpenedContainer]: drawerOpened
          }
        )}
      >
        <Grid size={12} className="relative">
          <DashboardHeader
            dispatch={dispatch}
            upgradePlanLink={upgradePlanLink}
            setPreferencesTheme={setPreferencesTheme}
            openConfirm={openConfirm}
            drawerOpened={drawerOpened}
            layout={layout}
            onLayoutChange={this.hasLayoutPreview ? this.handleLayoutChange : undefined}
          />
        </Grid>

        <Grid size={12} className={classes.containerHeight}>
          <ActionBody
            access={access}
            dispatch={dispatch}
            preferencesCategoryWidth={preferences[DASHBOARD_CATEGORY_WIDTH_KEY]}
            setDashboardColumnWidth={setDashboardColumnWidth}
            drawerOpened={drawerOpened}
            skipSystemUser={Boolean(preferences[SYSTEM_USER_TUTORIAL_SKIP])}
            overviewLayout={overviewLayout}
          />
        </Grid>
      </Grid>
    );
  }
}

const mapStateToProps = (state: State) => ({
  drawerOpened: state.swipeableDrawer.opened,
  preferences: state.userPreferences,
  upgradePlanLink: state.dashboard.upgradePlanLink,
  access: state.access
});

const mapDispatchToProps = (dispatch: Dispatch<any>) => ({
  dispatch,
  getDashboardPreferences: () => dispatch(getUserPreferences([DASHBOARD_CATEGORY_WIDTH_KEY, SYSTEM_USER_TUTORIAL_SKIP])),
  setDashboardColumnWidth: (key: PreferenceEnum, value: string) => dispatch(setUserPreference({ key, value })),
  setPreferencesTheme: (value: ThemeValues) => dispatch(setUserPreference({ key: DASHBOARD_THEME_KEY, value })),
  openConfirm: props => dispatch(showConfirm(props)),
  toggleSwipeableDrawer: () => dispatch(toggleSwipeableDrawer(VARIANTS.persistent)),
  checkPermissions: () => {
    dispatch(checkPermissions({ path: "/a/v1/list/plain?entity=Course", method: "GET" }));
    dispatch(checkPermissions({ path: "/a/v1/list/plain?entity=Site", method: "GET" }));
    dispatch(checkPermissions({ path: "/a/v1/list/plain?entity=Contact", method: "GET" }));
    dispatch(checkPermissions({ path: "/a/v1/list/plain?entity=CourseClass", method: "GET" }));
    dispatch(checkPermissions({ path: "/a/v1/list/plain?entity=SystemUser", method: "GET" }));
  }
});

export default connect<any, any, any>(mapStateToProps, mapDispatchToProps)(withStyles(Dashboard, styles));

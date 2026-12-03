/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { PreferenceEnum } from '@api/model';
import Grid from '@mui/material/Grid';
import Typography from '@mui/material/Typography';
import $t from '@t';
import clsx from 'clsx';
import { AppTheme, ResizableWrapper } from 'ish-ui';
import React from 'react';
import { Dispatch } from 'redux';
import { withStyles } from 'tss-react/mui';
import { IAction } from '../../../../common/actions/IshAction';
import instantFetchErrorHandler from '../../../../common/api/fetch-errors-handlers/InstantFetchErrorHandler';
import { SWIPEABLE_SIDEBAR_WIDTH } from '../../../../common/components/layout/swipeable-sidebar/SwipeableSidebar';
import NewsRender from '../../../../common/components/news/NewsRender';
import { AccessState } from '../../../../common/reducers/accessReducer';
import EntityService from '../../../../common/services/EntityService';
import { pilotSectionTitleSx } from '../../../../common/styles/workspaceStyles';
import { DASHBOARD_CATEGORY_WIDTH_KEY } from '../../../../constants/Config';
import DashboardQuickActions from './components/DashboardQuickActions';
import DashboardToday from './components/DashboardToday';
import Statistics from './components/Statistics';
import TutorialPanel from './components/TutorialPanel';
import tutorials from './tutorials.json';

const styles = (theme: AppTheme) => ({
  root: {
    marginTop: "64px",
    height: "calc(100% - 64px)"
  },
  rightSideBar: {
    display: "flex",
    backgroundColor: theme.palette.background.default,
    overflowY: "auto",
    minWidth: 370,
    padding: theme.spacing(3)
  },
  overview: {
    display: "block",
    overflowY: "auto",
    backgroundColor: theme.palette.background.default,
    color: theme.palette.text.primary,
    fontFamily: theme.typography.fontFamily,
    padding: theme.spacing(2),
    [theme.breakpoints.up('md')]: { padding: 28 }
  },
  overviewStatistics: {
    width: "100% !important",
    height: "auto !important",
    margin: "0 auto",
    border: `1px solid ${theme.palette.divider}`,
    borderRadius: 8,
    backgroundColor: theme.palette.background.paper,
    "& > div:first-of-type": {
      overflow: "visible"
    }
  },
  overviewResizeHandle: {
    display: "none"
  },
  overviewQuickActions: {
    maxWidth: 1280,
    margin: '0 auto'
  }
});

interface Props {
  classes?: any;
  setDashboardColumnWidth: (key: PreferenceEnum, value: string) => void;
  preferencesCategoryWidth?: string;
  preferencesNewsLatestReadDate?: string;
  drawerOpened?: boolean;
  skipSystemUser?: boolean;
  dispatch?: Dispatch<IAction>;
  access?: AccessState;
  overviewLayout?: boolean;
}

const dashboardFeedWidth = 370;

class ActionBody extends React.PureComponent<Props, any> {
  private updateChart;

  private drawerUpdated = true;

  private intervalIsSet = false;

  private interval = null;

  constructor(props) {
    super(props);

    this.state = {
      statisticsColumnWidth: props.preferencesCategoryWidth
        ? Number(props.preferencesCategoryWidth)
        : window.screen.width - dashboardFeedWidth,
      tutorialKey: null,
      customLink: null
    };
  }
  
  componentWillUnmount() {
    clearInterval(this.interval);
  }

  UNSAFE_componentWillReceiveProps(nextProps: Readonly<Props>): void {
    const { statisticsColumnWidth } = this.state;
    if (nextProps.drawerOpened === true) {
      if (this.drawerUpdated) {
        this.drawerUpdated = false;
        this.setState({
          statisticsColumnWidth: statisticsColumnWidth - SWIPEABLE_SIDEBAR_WIDTH
        });
      }
    } else if (nextProps.drawerOpened === false) {
      if (this.drawerUpdated === false) {
        this.drawerUpdated = true;
        this.setState({
          statisticsColumnWidth: statisticsColumnWidth + SWIPEABLE_SIDEBAR_WIDTH
        });
      }
    }
  }

  componentDidUpdate(prevProps: Readonly<Props>) {
    const { preferencesCategoryWidth, access } = this.props;

    if (!prevProps.preferencesCategoryWidth && preferencesCategoryWidth) {
      const windowSize = window.screen.width;
      let newPreferencesCategoryWidth = Number(preferencesCategoryWidth);
      if (newPreferencesCategoryWidth + SWIPEABLE_SIDEBAR_WIDTH + dashboardFeedWidth > windowSize) {
        newPreferencesCategoryWidth = windowSize - SWIPEABLE_SIDEBAR_WIDTH - dashboardFeedWidth;
      }
      this.setState({
        statisticsColumnWidth: Number(newPreferencesCategoryWidth)
      });
    }

    if (!this.intervalIsSet
      && access["/a/v1/list/plain?entity=Course"]
      && access["/a/v1/list/plain?entity=Site"]
      && access["/a/v1/list/plain?entity=Contact"]
      && access["/a/v1/list/plain?entity=CourseClass"]
      && access["/a/v1/list/plain?entity=SystemUser"]
    ) {
      this.intervalIsSet = true;
      this.interval = setInterval(this.checkTutorials, 10000);
      this.checkTutorials();
    }
  }

  setUpdateChart = updateChart => {
    this.updateChart = updateChart;
  };

  handleStatisticsResizeStop = (...props) => {
    const statisticsColumnWidth = props[2].getClientRects()[0].width;
    this.setState({ statisticsColumnWidth });

    this.props.setDashboardColumnWidth(DASHBOARD_CATEGORY_WIDTH_KEY, String(statisticsColumnWidth));
  };

  handleStatisticsResize = () => {
    if (this.updateChart) {
      this.updateChart();
    }
  };

  getTutorial = async () => {
    const { access } = this.props;

    for (const tutorialKey in tutorials) {
      switch (tutorialKey) {
        case "course": {
          const courseAccess = access["/a/v1/list/plain?entity=Course"] && access["/a/v1/list/plain?entity=Course"]["GET"];
          if (!courseAccess) break;
          const courseResponse = await EntityService.getPlainRecords("Course", "id", "id not is null", 1);
          if (!courseResponse?.rows?.length) {
            return tutorialKey;
          }
          break;
        }
        case "site": {
          const siteAccess = access["/a/v1/list/plain?entity=Site"] && access["/a/v1/list/plain?entity=Site"]["GET"];
          if (!siteAccess) break;
          const siteResponse = await EntityService.getPlainRecords("Site", "id,name", "id not is null", 2);
          if (!siteResponse?.rows?.length) {
            return tutorialKey;
          }
          if (siteResponse?.rows?.length === 1 && siteResponse.rows[0].values[1] === "Default site") {
            this.setState({
              customLink: `/site/${siteResponse.rows[0].values[0]}`
            });
            return tutorialKey;
          }
          break;
        }
        case "tutor": {
          const tutorAccess = access["/a/v1/list/plain?entity=Contact"] && access["/a/v1/list/plain?entity=Contact"]["GET"];
          if (!tutorAccess) break;
          const tutorResponse = await EntityService.getPlainRecords("Contact", "id", "id not is null and isTutor is true", 1);
          if (!tutorResponse?.rows?.length) {
            return tutorialKey;
          }
          break;
        }
        case "courseclass": {
          const courseClassAccess = access["/a/v1/list/plain?entity=CourseClass"] && access["/a/v1/list/plain?entity=CourseClass"]["GET"];
          if (!courseClassAccess) break;
          const courseClassResponse = await EntityService.getPlainRecords("CourseClass", "id", "id not is null", 1);
          if (!courseClassResponse?.rows?.length) {
            return tutorialKey;
          }
          break;
        }
        case "systemuser": {
          const systemUserAccess = access["/a/v1/list/plain?entity=SystemUser"] && access["/a/v1/list/plain?entity=SystemUser"]["GET"];
          if (!systemUserAccess) break;
          const systemUserResponse = await EntityService.getPlainRecords("SystemUser", "id", "id not is null", 2);
          if (systemUserResponse?.rows?.length === 1) {
            return tutorialKey;
          }
          break;
        }
      }
    }
    return null;
  };

  checkTutorials = async () => {
    const { dispatch } = this.props;

    try {
      const tutorialKey = await this.getTutorial();

      if (!tutorialKey) {
        clearInterval(this.interval);
      }

      this.setState(prev => ({
        tutorialKey,
        customLink: tutorialKey === "site" ? prev.customLink : null
      }));
    } catch (e) {
      instantFetchErrorHandler(dispatch, e);
    }
  };

  render() {
    const { classes, access, dispatch, skipSystemUser, overviewLayout } = this.props;
    const { statisticsColumnWidth, tutorialKey, customLink } = this.state;

    const showTutorial = skipSystemUser && tutorialKey === "systemuser" ? false : Boolean(tutorialKey);

    return (
      <Grid container wrap="nowrap" className={clsx(classes.root, { [classes.overview]: overviewLayout })}>
        {overviewLayout && (
          <div className={classes.overviewQuickActions}>
            <DashboardToday quickActions={<DashboardQuickActions access={access} dispatch={dispatch} />} />
            <Typography component="h2" sx={{ ...pilotSectionTitleSx, mb: 1.25 }}>
              {$t('dashboard_today_college_overview')}
            </Typography>
          </div>
        )}
        <ResizableWrapper
          minWidth={overviewLayout ? "0px" : "20%"}
          maxWidth={overviewLayout ? 1280 : "60%"}
          onResizeStop={overviewLayout ? undefined : this.handleStatisticsResizeStop}
          onResize={overviewLayout ? undefined : this.handleStatisticsResize}
          sidebarWidth={statisticsColumnWidth}
          className={overviewLayout ? classes.overviewStatistics : undefined}
          classes={overviewLayout ? { resizeLine: classes.overviewResizeHandle } : undefined}
          ignoreScreenWidth
        >
          <Grid size="grow">
            {showTutorial && (
              <TutorialPanel
                tutorial={tutorials[tutorialKey]}
                customLink={customLink}
              />
            )}
            <Statistics setUpdateChart={this.setUpdateChart} hideChart={showTutorial} overviewLayout={overviewLayout} />
          </Grid>
        </ResizableWrapper>
        {!overviewLayout && (
          <Grid size="grow" className={classes.rightSideBar}>
            <NewsRender showPlaceholder />
          </Grid>
        )}
      </Grid>
    );
  }
}

export default withStyles(ActionBody, styles);

/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { combineEpics } from "redux-observable";
import { EpicGetDashboardBlogPosts } from "./EpicGetDashboardBlogPosts";
import { EpicGetDashboardScripts } from "./EpicGetDashboardScripts";
import { EpicGetDashboardSearch } from "./EpicGetDashboardSearch";
import { EpicGetDashboardStatistics } from "./EpicGetDashboardStatistics";
import { EpicGetPilotClasses } from './EpicGetPilotClasses';
import { EpicGetTodayNeedsYou } from './EpicGetTodayNeedsYou';
import { EpicGetTodayView, EpicSaveTodayView } from './EpicTodayView';

export const EpicDashboard = combineEpics(
  EpicGetDashboardStatistics,
  EpicGetDashboardSearch,
  EpicGetDashboardBlogPosts,
  EpicGetDashboardScripts,
  EpicGetPilotClasses,
  EpicGetTodayNeedsYou,
  EpicGetTodayView,
  EpicSaveTodayView
);

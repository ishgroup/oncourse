/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { SearchGroup, StatisticData } from "@api/model";
import { NeedsYouMissingTutorRow, NeedsYouState } from '../needsYou';
import { PilotClassList } from '../pilot';
import { TodayViewState } from '../todayView';

export interface DashboardState {
  sessionEpoch: number;
  statistics: {
    updating: boolean;
    data: StatisticData;
  };
  searchResults: {
    updating: boolean;
    results: SearchGroup[];
  };
  scripts: {
    name: string;
    description: string;
    id: number;
  }[];
  upgradePlanLink?: string;
  userSearch?: string;
  blogPosts?: any;
  pilotClasses?: PilotClassList;
  needsYou?: NeedsYouState;
  needsYouTutors?: NeedsYouState<NeedsYouMissingTutorRow>;
  todayView?: TodayViewState;
}

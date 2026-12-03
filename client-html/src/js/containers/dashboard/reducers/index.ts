/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { GET_ON_DEMAND_SCRIPTS_FULFILLED } from "../../../common/actions";
import { IAction } from "../../../common/actions/IshAction";
import { POST_AUTHENTICATION_FULFILLED } from '../../login/actions';
import { GET_IS_LOGGED_FULFILLED } from '../../preferences/actions';
import {
  GET_BLOG_POSTS_FULFILLED,
  GET_DASHBOARD_SEARCH,
  GET_DASHBOARD_SEARCH_FULFILLED,
  GET_DASHBOARD_STATISTIC,
  GET_DASHBOARD_STATISTIC_FULFILLED,
  GET_PILOT_CLASSES,
  GET_PILOT_CLASSES_FULFILLED,
  GET_TODAY_NEEDS_YOU,
  GET_TODAY_NEEDS_YOU_FULFILLED,
  GET_TODAY_VIEW,
  SAVE_TODAY_VIEW,
  TODAY_VIEW_RESULT
} from "../actions";
import { DashboardState } from "./state";

class DashboardStateClass implements DashboardState {
  sessionEpoch = 1;

  statistics = {
    updating: false,
    data: null
  };

  searchResults = {
    updating: false,
    results: []
  };

  categories = [];

  scripts = [];

  blogPosts = [];
}

export const dashboardReducer = (previous: DashboardState | undefined, action: IAction<any>): DashboardState => {
  const state: DashboardState = previous ?? new DashboardStateClass();
  switch (action.type) {
    case POST_AUTHENTICATION_FULFILLED:
    case GET_IS_LOGGED_FULFILLED:
      if (action.type === GET_IS_LOGGED_FULFILLED && action.payload !== false) return state;
      return {
        ...state, sessionEpoch: state.sessionEpoch + 1, todayView: undefined, pilotClasses: undefined, needsYou: undefined, needsYouTutors: undefined
      };

    case GET_TODAY_VIEW:
      return state.sessionEpoch === action.payload.sessionEpoch
        ? { ...state, todayView: { ...action.payload, status: 'loading', categories: [], selectedIds: [] } } : state;

    case SAVE_TODAY_VIEW:
      return state.sessionEpoch === action.payload.sessionEpoch && state.todayView?.status === 'ready'
        ? { ...state, todayView: { ...state.todayView, requestId: action.payload.requestId, saveStatus: 'saving' } } : state;

    case TODAY_VIEW_RESULT:
      return state.sessionEpoch === action.payload.sessionEpoch && state.todayView?.requestId === action.payload.requestId
        ? { ...state, todayView: { ...state.todayView, ...action.payload } } : state;

    case GET_PILOT_CLASSES:
      return state.sessionEpoch === action.payload.sessionEpoch
        ? { ...state, pilotClasses: { ...action.payload, status: 'loading', rows: [] } } : state;

    case GET_PILOT_CLASSES_FULFILLED:
      return state.sessionEpoch === action.payload.sessionEpoch && state.pilotClasses?.requestId === action.payload.requestId
        ? { ...state, pilotClasses: action.payload } : state;

    case GET_TODAY_NEEDS_YOU:
    case GET_TODAY_NEEDS_YOU_FULFILLED: {
      if (state.sessionEpoch !== action.payload.sessionEpoch) return state;
      const key = action.payload.check === 'missingTutor' ? 'needsYouTutors' : 'needsYou';
      if (action.type === GET_TODAY_NEEDS_YOU) {
        return { ...state, [key]: { ...action.payload, status: 'loading', rows: [] } };
      }
      return state[key]?.requestId === action.payload.requestId ? { ...state, [key]: action.payload } : state;
    }

    case GET_DASHBOARD_SEARCH_FULFILLED:
    case GET_DASHBOARD_STATISTIC_FULFILLED:
    case GET_ON_DEMAND_SCRIPTS_FULFILLED: {
      return {
        ...state,
        ...action.payload
      };
    }

    case GET_DASHBOARD_SEARCH: {
      return {
        ...state,
        userSearch: action.payload.search,
        searchResults: {
          updating: true,
          results: state.searchResults.results
        }
      };
    }

    case GET_DASHBOARD_STATISTIC: {
      return {
        ...state,
        statistics: {
          updating: true,
          data: state.statistics.data
        }
      };
    }

    case GET_BLOG_POSTS_FULFILLED: {
      return {
        ...state,
        ...action.payload
      };
    }

    default:
      return state;
  }
};

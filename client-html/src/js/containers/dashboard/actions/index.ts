import { _toRequestType, FULFILLED } from "../../../common/actions/ActionUtils";

export const GET_DASHBOARD_SEARCH = _toRequestType("get/dashboard/search");
export const GET_DASHBOARD_SEARCH_FULFILLED = FULFILLED(GET_DASHBOARD_SEARCH);

export const GET_DASHBOARD_STATISTIC = _toRequestType("get/dashboard/statistic");
export const GET_DASHBOARD_STATISTIC_FULFILLED = FULFILLED(GET_DASHBOARD_STATISTIC);

export const GET_BLOG_POSTS = _toRequestType("get/dashboard/blog");
export const GET_BLOG_POSTS_FULFILLED = FULFILLED(GET_BLOG_POSTS);

export const GET_PILOT_CLASSES = _toRequestType('get/dashboard/pilot-classes');
export const GET_PILOT_CLASSES_FULFILLED = FULFILLED(GET_PILOT_CLASSES);
export const GET_TODAY_NEEDS_YOU = _toRequestType('get/dashboard/today-needs-you');
export const GET_TODAY_NEEDS_YOU_FULFILLED = FULFILLED(GET_TODAY_NEEDS_YOU);
export const GET_TODAY_VIEW = _toRequestType('get/dashboard/today-view');
export const SAVE_TODAY_VIEW = _toRequestType('save/dashboard/today-view');
export const TODAY_VIEW_RESULT = FULFILLED(GET_TODAY_VIEW);

let pilotClassRequestId = 0;

export const getPilotClasses = (query: string, categoryIds: number[], sessionEpoch: number) => ({
  type: GET_PILOT_CLASSES,
  payload: { requestId: ++pilotClassRequestId, query, categoryIds, sessionEpoch, scopeKey: categoryIds.join(',') }
});

let needsYouRequestId = 0;

export type TodayNeedsYouCheck = 'minimumEnrolments' | 'missingTutor';

export const getTodayNeedsYou = (categoryIds: number[], sessionEpoch: number, check: TodayNeedsYouCheck = 'minimumEnrolments') => ({
  type: GET_TODAY_NEEDS_YOU,
  payload: { requestId: ++needsYouRequestId, categoryIds, sessionEpoch, scopeKey: categoryIds.join(','), check }
});

let todayViewRequestId = 0;

export const getTodayView = (sessionEpoch: number) => ({
  type: GET_TODAY_VIEW,
  payload: { sessionEpoch, requestId: ++todayViewRequestId }
});

export const saveTodayView = (sessionEpoch: number, selectedIds: number[]) => ({
  type: SAVE_TODAY_VIEW,
  payload: { sessionEpoch, selectedIds, requestId: ++todayViewRequestId }
});

export const getDashboardBlogPosts = () => ({
  type: GET_BLOG_POSTS
});

export const getDashboardStatistic = () => ({
  type: GET_DASHBOARD_STATISTIC
});

export const getDashboardSearch = (search: string) => ({
  type: GET_DASHBOARD_SEARCH,
  payload: { search }
});

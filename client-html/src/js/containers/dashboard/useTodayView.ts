/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { useCallback, useEffect, useMemo } from 'react';
import { useAppDispatch, useAppSelector } from '../../common/utils/hooks';
import { getTodayView } from './actions';
import { isGippslandPilot } from './pilot';
import { resolveTodayCategories } from './todayView';

export const useTodayView = (showAll: boolean, enabled = true) => {
  const dispatch = useAppDispatch();
  const loggedIn = useAppSelector(state => state.preferences.isLogged === true);
  const sessionEpoch = useAppSelector(state => state.dashboard.sessionEpoch);
  const savedView = useAppSelector(state => state.dashboard.todayView);
  const available = enabled && loggedIn && isGippslandPilot();
  const view = available && savedView?.sessionEpoch === sessionEpoch ? savedView : undefined;

  const retry = useCallback(() => {
    if (available) dispatch(getTodayView(sessionEpoch));
  }, [available, dispatch, sessionEpoch]);

  useEffect(retry, [retry]);

  const scope = useMemo(() => {
    if (available && showAll) return { ids: [], labels: [], missingIds: [] };
    if (view?.status !== 'ready') return undefined;
    const resolved = resolveTodayCategories(view.categories, view.selectedIds);
    return view.selectedIds.length && !resolved.ids.length ? undefined : resolved;
  }, [available, showAll, view]);

  return { available, sessionEpoch, view, scope, retry };
};

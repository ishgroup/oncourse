/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { useCallback, useEffect, useMemo } from 'react';
import { useAppDispatch, useAppSelector } from '../../common/utils/hooks';
import { getSystemUserData } from '../login/actions';
import { getTodayView } from './actions';
import { isGippslandPilot } from './pilot';
import { resolveTodayCategories } from './todayView';

export const useTodayView = (showAll: boolean, enabled = true) => {
  const dispatch = useAppDispatch();
  const ownerId = useAppSelector(state => state.systemUser.id);
  const savedView = useAppSelector(state => state.dashboard.todayView);
  const view = savedView?.ownerId === ownerId ? savedView : undefined;

  const retry = useCallback(() => {
    if (!enabled || !isGippslandPilot()) return;
    if (ownerId) dispatch(getTodayView(ownerId));
    else dispatch(getSystemUserData());
  }, [dispatch, enabled, ownerId]);

  useEffect(retry, [retry]);

  const scope = useMemo(() => {
    if (showAll) return { ids: [], labels: [], missingIds: [] };
    if (view?.status !== 'ready') return undefined;
    const resolved = resolveTodayCategories(view.categories, view.selectedIds);
    return view.selectedIds.length && !resolved.ids.length ? undefined : resolved;
  }, [showAll, view]);

  return { ownerId, view, scope, retry };
};

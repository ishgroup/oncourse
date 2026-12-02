/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { PreferenceEnum, Tag } from '@api/model';

export const TODAY_VIEW_KEY: PreferenceEnum = 'html.dashboard.today.view';

export interface TodayCategory {
  id: number;
  name: string;
  children?: TodayCategory[];
}

export interface TodayViewState {
  sessionEpoch: number;
  requestId: number;
  status: 'loading' | 'ready' | 'error';
  categories: TodayCategory[];
  selectedIds: number[];
  saveStatus?: 'saving' | 'saved' | 'error';
}

const validId = (id: number) => Number.isSafeInteger(id) && id > 0;

export const normaliseCategoryIds = (ids: number[]): number[] => {
  if (!Array.isArray(ids) || ids.some(id => !validId(id))) throw new Error('Invalid Today category selection');
  return [...new Set(ids)].sort((a, b) => a - b);
};

export const readTodayCategoryIds = (value: string): number[] => {
  if (typeof value !== 'string') throw new Error('Missing Today view preference');
  return value ? normaliseCategoryIds(JSON.parse(value)) : [];
};

const courseCategory = (tag: Tag): TodayCategory => ({
  id: tag.id,
  name: tag.name,
  children: (tag.childTags || []).filter(child => validId(child.id) && child.name).map(courseCategory)
});

export const courseCategories = (tags: Tag[]): TodayCategory[] => {
  if (!Array.isArray(tags)) throw new Error('Missing course categories');
  return tags.flatMap(group => (group.childTags || []).filter(tag => validId(tag.id) && tag.name).map(tag => {
    const category = courseCategory(tag);
    if (tags.length > 1 && group.name) category.name = `${group.name} · ${category.name}`;
    return category;
  }));
};

const subtreeIds = (node: TodayCategory): number[] => [node.id, ...(node.children || []).flatMap(subtreeIds)];

export const resolveTodayCategories = (categories: TodayCategory[], selectedIds: number[]) => {
  const nodes = new Map<number, { node: TodayCategory; label: string }>();
  const visit = (node: TodayCategory, parents: string[]) => {
    const names = [...parents, node.name];
    nodes.set(node.id, { node, label: names.join(' › ') });
    (node.children || []).forEach(child => visit(child, names));
  };
  categories.forEach(category => visit(category, []));
  const matching = selectedIds.map(id => nodes.get(id)).filter(Boolean);
  return {
    ids: normaliseCategoryIds(matching.flatMap(({ node }) => subtreeIds(node))),
    labels: matching.map(({ label }) => label),
    missingIds: selectedIds.filter(id => !nodes.has(id))
  };
};

export const todayCategoryPredicate = (path: 'course' | 'courseClass.course', ids: readonly number[]) => {
  const selected = normaliseCategoryIds([...ids]);
  return selected.length ? `${path}.taggingRelations.tag.id in (${selected.join(',')})` : '';
};

/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import {
  Alert, Box, Button, Checkbox, CircularProgress, Dialog, DialogActions, DialogContent, DialogTitle,
  FormControlLabel, Typography
} from '@mui/material';
import $t from '@t';
import React, { useEffect, useId, useMemo, useState } from 'react';

export interface TodayCategory {
  id: number;
  name: string;
  children?: TodayCategory[];
}

interface Props {
  open: boolean;
  categories: TodayCategory[];
  selectedIds: number[];
  loading: boolean;
  saving: boolean;
  error?: string;
  onClose: () => void;
  onSave: (ids: number[]) => void;
}

const subtreeIds = (category: TodayCategory): number[] => [
  category.id,
  ...(category.children ?? []).flatMap(subtreeIds)
];

const expandSelection = (categories: TodayCategory[], selected: Set<number>): number[] => categories.flatMap(category => (
  selected.has(category.id) ? subtreeIds(category) : expandSelection(category.children ?? [], selected)
));

const canonicalSelection = (categories: TodayCategory[], selected: Set<number>): number[] => categories.flatMap(category => (
  subtreeIds(category).every(id => selected.has(id)) ? [category.id] : canonicalSelection(category.children ?? [], selected)
));

const CategoryList = ({ categories, picked, disabled, ancestors, onToggle }: {
  categories: TodayCategory[];
  picked: Set<number>;
  disabled: boolean;
  ancestors: TodayCategory[];
  onToggle: (category: TodayCategory, ancestors: TodayCategory[]) => void;
}) => (
  <Box component="ul" sx={{
    m: 0, p: 0, listStyle: 'none',
    ...(ancestors.length ? { pl: 1.5, ml: 1.25, borderLeft: 1, borderColor: 'divider' } : {})
  }}>
    {categories.map(category => {
      const ids = subtreeIds(category);
      const checked = ids.every(id => picked.has(id));
      const partial = !checked && ids.some(id => picked.has(id));
      return (
        <Box component="li" key={category.id}>
          <FormControlLabel
            label={category.name}
            disabled={disabled}
            sx={{ m: 0, minHeight: 42, '& .MuiFormControlLabel-label': { overflowWrap: 'anywhere' } }}
            control={(
              <Checkbox
                color="secondary"
                checked={checked}
                indeterminate={partial}
                slotProps={{ input: { 'aria-checked': partial ? 'mixed' : checked } }}
                onChange={() => onToggle(category, ancestors)}
              />
            )}
          />
          {Boolean(category.children?.length) && (
            <CategoryList categories={category.children} picked={picked} disabled={disabled}
              ancestors={[...ancestors, category]} onToggle={onToggle} />
          )}
        </Box>
      );
    })}
  </Box>
);

const DashboardTodayViewDialog = ({
  open, categories, selectedIds, loading, saving, error, onClose, onSave
}: Props) => {
  const titleId = useId();
  const promptId = useId();
  const [draft, setDraft] = useState<Set<number> | null>(null);
  const initialSelection = useMemo(() => new Set(expandSelection(categories, new Set(selectedIds))), [categories, selectedIds]);
  const picked = draft ?? initialSelection;

  useEffect(() => {
    if (!open) setDraft(null);
  }, [open]);

  const toggle = (category: TodayCategory, ancestors: TodayCategory[]) => {
    const ids = subtreeIds(category);
    const next = new Set(picked);
    if (ids.every(id => next.has(id))) {
      // An ancestor still selected would imply the removed category.
      [...ids, ...ancestors.map(ancestor => ancestor.id)].forEach(id => next.delete(id));
    } else {
      ids.forEach(id => next.add(id));
      [...ancestors].reverse().forEach(ancestor => {
        if (ancestor.children.every(child => subtreeIds(child).every(id => next.has(id)))) next.add(ancestor.id);
      });
    }
    setDraft(next);
  };

  return (
    <Dialog
      open={open}
      onClose={saving ? undefined : onClose}
      aria-labelledby={titleId}
      aria-describedby={promptId}
      fullWidth
      maxWidth="sm"
    >
      <DialogTitle id={titleId}>{$t('dashboard_today_view_title')}</DialogTitle>
      <DialogContent dividers>
        <Typography id={promptId} variant="body2" color="text.secondary" sx={{ mb: 2 }}>
          {$t('dashboard_today_view_prompt')}
        </Typography>
        {error && <Alert severity="error" sx={{ mb: 2 }}>{error}</Alert>}
        {loading && <CircularProgress size={22} aria-label={$t('loading')} />}
        {!loading && !categories.length && !error && (
          <Typography color="text.secondary">{$t('dashboard_today_view_empty')}</Typography>
        )}
        {!loading && Boolean(categories.length) && (
          <>
            <Box sx={{ display: 'flex', gap: 1, flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center' }}>
              <Typography component="h3" variant="subtitle2" role="status">
                {$t(picked.size ? 'dashboard_today_view_categories' : 'dashboard_today_view_all')}
              </Typography>
              <Button color="secondary" size="small" disabled={saving || !picked.size} onClick={() => setDraft(new Set())}>
                {$t('dashboard_today_view_clear')}
              </Button>
            </Box>
            <CategoryList categories={categories} picked={picked} disabled={saving} ancestors={[]} onToggle={toggle} />
          </>
        )}
      </DialogContent>
      <DialogActions sx={{ flexWrap: 'wrap', gap: 1 }}>
        <Button color="secondary" disabled={saving} onClick={onClose}>{$t('cancel')}</Button>
        <Button variant="contained" color="secondary" disabled={loading || saving || Boolean(error && !categories.length)}
          onClick={() => onSave(canonicalSelection(categories, picked))}>
          {$t(saving ? 'dashboard_today_view_saving' : 'dashboard_today_view_save')}
        </Button>
      </DialogActions>
    </Dialog>
  );
};

export default DashboardTodayViewDialog;

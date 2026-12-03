/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { Box, Button, Paper, Typography } from '@mui/material';
import Grid, { GridSize } from '@mui/material/Grid';
import { alpha } from '@mui/material/styles';
import clsx from 'clsx';
import { AnyArgFunction, makeAppStyles } from 'ish-ui';
import React, { useEffect, useRef, useState } from 'react';
import { RouteComponentProps, withRouter } from 'react-router';
import { APP_BAR_HEIGHT, TAB_LIST_SCROLL_TARGET_ID } from '../../../constants/Config';
import { EditViewProps } from '../../../model/common/ListView';
import { pilotActionSx, pilotPanelSx } from '../../styles/workspaceStyles';
import { LSGetItem, LSSetItem } from '../../utils/storage';
import SideBarHeader from '../layout/side-bar-list/SideBarHeader';
import NewsRender from '../news/NewsRender';

const useStyles = makeAppStyles()(theme => ({
  listContainer: {
    flex: 1,
    overflowY: 'auto',
    flexDirection: "column",
    backgroundColor: theme.tabList.listContainer.backgroundColor,
    padding: theme.spacing(4)
  },
  listContainerInner: {
    marginBottom: theme.spacing(8),
    color: theme.tabList.listItemRoot.color
  },
  indicator: {
    display: "none"
  }
}));

export interface TabsListItem<E = any> {
  readonly type?: string;
  component: (props: EditViewProps<E> & any) => React.ReactNode;
  labelAdornment?: React.ReactNode;
  expandable?: boolean;
  label: string;
}

interface Props {
  items: TabsListItem[];
  onParentScroll: AnyArgFunction;
  classes?: any;
  itemProps?: EditViewProps & any;
  newsOffset?: string;
  presentation?: {
    header: React.ReactNode;
    navigationLabel: string;
    detailsLabel: string;
    guide?: {
      step: string;
      sectionTypes: string[];
      expandFirst?: boolean;
      onRevealSection: (type: string) => void;
    };
  };
}

const TABLIST_LOCAL_STORAGE_KEY = "localstorage_key_tab_list";

const getLayoutArray = (twoColumn: boolean): { [key: string]: GridSize }[] => (twoColumn ? [{ xs: 10 }, { xs: 2 }] : [{ xs: 12 }, { xs: "auto" }]);

const TabsList = React.memo<Props & RouteComponentProps>((
  {
    items, 
    itemProps = {},
    history, 
    location,
    newsOffset,
    onParentScroll,
    presentation
  }
) => {
  const { classes } = useStyles();
  const scrolledPX = useRef<number>(0);
  const scrollNodes = useRef<HTMLElement[]>([]);
  const scrollContainer = useRef<HTMLDivElement>(null);

  const [selected, setSelected] = useState<string>(null);
  const [expanded, setExpanded] = useState<number[]>([]);
  const guide = presentation?.guide;
  const allTabs = items.map((item, index) => ({ item, index }));
  const visibleTabs = guide ? guide.sectionTypes.flatMap(type => allTabs.filter(({ item }) => item.type === type)) : allTabs;
  const visibleIndexes = new Set(visibleTabs.map(({ index }) => index));

  const scrollToSelected = (i: TabsListItem, index) => {
    setSelected(i.label);
    
    const item = scrollNodes.current.find(sn => sn?.id === i.label);
    const container = scrollContainer.current;

    if (!item || !container) return;

    const top = presentation
      ? item.getBoundingClientRect().top - container.getBoundingClientRect().top + container.scrollTop - 12
      : item.offsetTop - APP_BAR_HEIGHT;

    container.scrollTo({
      top,
      behavior: 'smooth'
    });

    if (i.expandable && !expanded.includes(index)) {
      setTimeout(() => {
        setExpanded([...expanded, index]);
      }, 300);
    }
  };

  useEffect(() => {
    const stored = JSON.parse(LSGetItem(TABLIST_LOCAL_STORAGE_KEY));
    if (stored && stored[itemProps.rootEntity]) {
      setExpanded(stored[itemProps.rootEntity]);
    }
  }, []);

  useEffect(() => {
    if (!selected && items.length) {
      setSelected(items[0].label);
    }
  }, [items.length, selected]);

  useEffect(() => {
    const stored = JSON.parse(LSGetItem(TABLIST_LOCAL_STORAGE_KEY));
    let updated = {};
    if (stored) {
      updated = { ...stored };
    }
    updated[itemProps.rootEntity] = expanded;
    LSSetItem(TABLIST_LOCAL_STORAGE_KEY, JSON.stringify(updated));
  }, [expanded, itemProps.rootEntity]);

  useEffect(() => {
    if (location.search) {
      const search = new URLSearchParams(location.search);
      const expandTab = Number(search.get("expandTab"));

      if (search.has("expandTab")) {
        if (items[expandTab]) {
          const target = items[expandTab];
          if (guide && !visibleIndexes.has(expandTab)) guide.onRevealSection(target.type);
          setTimeout(() => {
            scrollToSelected(target, expandTab);
          }, 300);
        }

        search.delete("expandTab");

        const updatedSearch = decodeURIComponent(search.toString());

        history.replace({
          pathname: location.pathname,
          search: updatedSearch ? `?${updatedSearch}` : ""
        });
      }
    }
  }, [location.search]);

  useEffect(() => {
    scrollNodes.current = scrollNodes.current.slice(0, items.length);
  }, [items]);

  useEffect(() => {
    if (!guide) return;
    const first = visibleTabs[0];
    if (scrollContainer.current) scrollContainer.current.scrollTop = 0;
    if (first) setSelected(first.item.label);
    if (first && guide.expandFirst) {
      setExpanded(current => current.includes(first.index) ? current : [...current, first.index]);
    }
  }, [guide?.step]);

  const onScroll = e => {
    if (!itemProps.twoColumn && !presentation) {
      return;
    }

    if (e.target.id !== TAB_LIST_SCROLL_TARGET_ID) {
      return;
    }

    onParentScroll?.(e);

    if (presentation) {
      const container = scrollContainer.current;
      const top = container.getBoundingClientRect().top + 16;
      const atBottom = container.scrollHeight > container.clientHeight
        && container.scrollHeight - container.clientHeight - container.scrollTop < 2;
      const visibleNodes = visibleTabs.map(({ index }) => scrollNodes.current[index]);
      const section = atBottom ? visibleNodes[visibleNodes.length - 1]
        : visibleNodes.slice().reverse().find(node => node && node.getBoundingClientRect().top <= top);

      setSelected((section || visibleNodes[0])?.id);
      return;
    }

    const isScrollingDown = scrolledPX.current < e.target.scrollTop;

    scrolledPX.current = e.target.scrollTop;

    // scrolled to bottom
    if (e.target.scrollTop + e.target.offsetHeight === e.target.scrollHeight) {
      const newSelected = scrollNodes.current[scrollNodes.current.length - 1];
      if (newSelected) {
        setSelected(newSelected.id);
        return;
      }
    }

    const selectedIndex = scrollNodes.current.findIndex(sn => sn.id === selected);

    if (
      isScrollingDown
      && scrollNodes.current[selectedIndex]
      && e.target.scrollTop
        >= scrollNodes.current[selectedIndex].offsetHeight + scrollNodes.current[selectedIndex].offsetTop - APP_BAR_HEIGHT
    ) {
      if (selectedIndex + 1 <= scrollNodes.current.length - 1) {
        setSelected(scrollNodes.current[selectedIndex + 1].id);
      }
      return;
    }

    if (!isScrollingDown && scrollNodes.current[selectedIndex] && e.target.scrollTop < scrollNodes.current[selectedIndex].offsetTop - APP_BAR_HEIGHT) {
      if (selectedIndex - 1 >= 0) {
        setSelected(scrollNodes.current[selectedIndex - 1].id);
      }
    }
  };

  const content = items.map((item, tabIndex) => {
    const contentProps = {
      id: item.label,
      ref: (element: HTMLElement) => { scrollNodes.current[tabIndex] = element; },
      className: tabIndex === items.length - 1 ? "saveButtonTableOffset" : undefined,
    };
    const controls = item.component({ ...itemProps, expanded, setExpanded, tabIndex });

    return presentation ? (
      <Paper key={item.type || item.label} {...contentProps} variant="outlined" component="section"
        hidden={!visibleIndexes.has(tabIndex)} sx={{ ...pilotPanelSx, p: { xs: 0.5, sm: 1 }, display: visibleIndexes.has(tabIndex) ? undefined : 'none' }}>
        {controls}
      </Paper>
    ) : <div key={tabIndex} {...contentProps}>{controls}</div>;
  });

  if (presentation) {
    const narrowLayout = { columns: 'minmax(0, 1fr)', rows: 'auto minmax(0, 1fr)', areas: '"nav" "content"' };
    const wideLayout = { columns: 'minmax(0, 1fr) 15rem', rows: 'minmax(0, 1fr)', areas: '"content nav"' };
    const contentOnly = { columns: 'minmax(0, 1fr)', rows: 'minmax(0, 1fr)', areas: '"content"' };
    const layout = (part: keyof typeof narrowLayout) => {
      if (!visibleTabs.length) return contentOnly[part];
      return itemProps.twoColumn ? { xs: narrowLayout[part], lg: wideLayout[part] } : narrowLayout[part];
    };
    const buttonText = (item: TabsListItem) => {
      if (item.type === 'VET' || item.type === 'DET export') return item.label;
      return item.label.charAt(0) + item.label.slice(1).toLocaleLowerCase();
    };
    const currentSection = visibleTabs.find(({ item }) => item.label === selected)?.item;
    const presentedContent = guide ? [...visibleTabs.map(({ index }) => content[index]), ...content.filter((_, index) => !visibleIndexes.has(index))] : content;

    return (
      <Box className={itemProps.twoColumn ? "h-100" : "fullHeightWithoutAppBar"} sx={{
        display: 'grid',
        bgcolor: 'background.default',
        gridTemplateColumns: layout('columns'),
        gridTemplateRows: layout('rows'),
        gridTemplateAreas: layout('areas'),
        overflow: 'hidden',
        minWidth: 0
      }}>
        {visibleTabs.length > 0 && <Paper component="nav" square elevation={0} aria-label={presentation.navigationLabel} sx={{
          gridArea: 'nav',
          py: { xs: 0.75, lg: itemProps.twoColumn ? 2 : 0.75 },
          px: { xs: 1, lg: itemProps.twoColumn ? 1.5 : 1 },
          borderBottom: { xs: 1, lg: itemProps.twoColumn ? 0 : 1 },
          borderLeft: { xs: 0, lg: itemProps.twoColumn ? 1 : 0 },
          borderColor: 'divider',
          overflowX: 'auto',
          minWidth: 0
        }}>
          <Typography variant="body2" sx={{
            fontWeight: 700, px: 1, mb: 1, display: { xs: 'none', lg: itemProps.twoColumn ? 'block' : 'none' }
          }}>
            {presentation.navigationLabel}
          </Typography>
          <Box sx={{
            display: 'flex',
            flexDirection: { xs: 'row', lg: itemProps.twoColumn ? 'column' : 'row' },
            gap: 0.5
          }}>
            {visibleTabs.map(({ item, index }) => {
              const active = selected === item.label;
              return (
                <Box key={item.type || item.label} sx={{ flex: '0 0 auto' }}>
                  <Button
                    type="button"
                    fullWidth
                    aria-current={active ? 'location' : undefined}
                    onClick={() => scrollToSelected(item, index)}
                    sx={theme => ({
                      whiteSpace: 'nowrap',
                      justifyContent: 'flex-start',
                      ...pilotActionSx,
                      fontWeight: active ? 700 : 550,
                      color: 'text.primary',
                      borderRadius: 2,
                      backgroundColor: active ? alpha(theme.palette.secondary.main, 0.14) : undefined
                    })}
                  >
                    {buttonText(item)}
                  </Button>
                  {item.labelAdornment && (
                    <Typography component="div" variant="caption" className="text-pre-wrap" sx={{
                      display: { xs: 'none', lg: itemProps.twoColumn ? 'block' : 'none' },
                      color: 'text.secondary',
                      pl: 1.25,
                      pr: 4
                    }}>
                      {item.labelAdornment}
                    </Typography>
                  )}
                </Box>
              );
            })}
          </Box>
          {currentSection?.labelAdornment && (
            <Box
              key={currentSection.type || currentSection.label}
              component="details"
              sx={{
                display: { xs: 'block', lg: itemProps.twoColumn ? 'none' : 'block' },
                p: 1,
                maxHeight: 'min(35vh, 12rem)',
                overflowY: 'auto',
                '& summary': { cursor: 'pointer', fontSize: '0.875rem', fontWeight: 650 }
              }}
            >
              <summary>{buttonText(currentSection)} · {presentation.detailsLabel}</summary>
              <Typography component="div" variant="body2" className="text-pre-wrap" sx={{ pt: 0.75, pr: 4 }}>
                {currentSection.labelAdornment}
              </Typography>
            </Box>
          )}
        </Paper>}
        <Box id={TAB_LIST_SCROLL_TARGET_ID} ref={scrollContainer} onScroll={onScroll} sx={{
          gridArea: 'content',
          minWidth: 0,
          minHeight: 0,
          overflowY: 'auto',
          overscrollBehavior: 'contain'
        }}>
          <NewsRender newsOffset={newsOffset} twoColumn={itemProps.twoColumn} page className="p-3" />
          <Box sx={{
            px: { xs: 1, sm: 2, lg: 3 },
            pb: 3,
            display: 'grid',
            gridTemplateColumns: 'minmax(0, 1fr)',
            gap: { xs: 1.5, md: 2 },
            maxWidth: 1440,
            mx: 'auto'
          }}>
            {presentation.header}
            {presentedContent}
          </Box>
        </Box>
      </Box>
    );
  }

  const layoutArray = getLayoutArray(itemProps.twoColumn);

  return (
    <Grid container className={clsx("overflow-hidden", itemProps.twoColumn ? "h-100" : "fullHeightWithoutAppBar")}>
      <Grid
        size={layoutArray[0].xs}
        className="overflow-y-auto overflow-x-hidden h-100"
        onScroll={onScroll}
        id={TAB_LIST_SCROLL_TARGET_ID}
        ref={scrollContainer}
      >
        <NewsRender newsOffset={newsOffset} twoColumn={itemProps.twoColumn} page className="p-3" />
        {content}
      </Grid>
      {itemProps.twoColumn && (
        <Grid size={layoutArray[1].xs} className="d-flex h-100">
          <div className={classes.listContainer}>
            <div className={classes.listContainerInner}>
              {items.map((i, index) => (
                <SideBarHeader
                  label={i.label}
                  labelAdornment={i.labelAdornment}
                  selected={i.label === selected}
                  onClick={() => scrollToSelected(i, index)}
                  key={index}
                />
              ))}
            </div>
          </div>
        </Grid>
      )}
    </Grid>
  );
});

export default withRouter(TabsList);

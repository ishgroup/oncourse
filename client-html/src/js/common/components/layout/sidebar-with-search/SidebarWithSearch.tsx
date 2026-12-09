import clsx from "clsx";
import { AnyArgFunction, NumberArgFunction, ResizableWrapper } from "ish-ui";
import React, { useCallback, useEffect, useMemo, useState } from "react";
import { Route, Routes, useResolvedPath } from "react-router-dom";
import { LIST_SIDE_BAR_DEFAULT_WIDTH } from "../../../../constants/Config";
import { CommonListFilter } from "../../../../model/common/sidebar";
import { MainRoute } from "../../../../routes";
import LoadingIndicator from "../../progress/LoadingIndicator";
import Drawer from "../Drawer";
import HamburgerMenu from "../swipeable-sidebar/components/HamburgerMenu";
import { VARIANTS } from "../swipeable-sidebar/utils";
import FiltersList from "./components/FiltersList";
import SidebarSearch from "./components/SidebarSearch";

interface Props {
  leftColumnWidth: number;
  onInit?: AnyArgFunction;
  updateColumnsWidth: NumberArgFunction;
  SideBar: React.ComponentType<any>;
  AppFrame?: React.ComponentType<any>;
  filters?: CommonListFilter[];
  noSearch?: boolean;
  appFrameClass?: string;
  routes?: MainRoute[];
}

export const SidebarWithSearch = (props: Props) => {
  const {
    leftColumnWidth,
    updateColumnsWidth,
    onInit,
    SideBar,
    AppFrame,
    noSearch,
    routes,
    filters = [],
    appFrameClass
  } = props;

  const [sidebarWidth, setSidebarWidth] = useState(leftColumnWidth || LIST_SIDE_BAR_DEFAULT_WIDTH);
  const [activeFilters, setActveFilters] = useState<boolean[]>(Array(filters.length).fill(false));
  const [search, setSearch] = useState("");

  // descendant routes are matched relative to the parent route
  const { pathname: parentPath } = useResolvedPath(".");

  const getRelativePath = (path: string) => (path.startsWith(`${parentPath}/`) ? path.slice(parentPath.length + 1) : path);

  useEffect(onInit, []);

  useEffect(() => {
    if (sidebarWidth !== leftColumnWidth) {
      setSidebarWidth(leftColumnWidth);
    }
  }, [leftColumnWidth]);

  const handleResizeCallback = useCallback(
    (...props) => {
      setSidebarWidth(props[2].getClientRects()[0].width);
    },
    [sidebarWidth]
  );

  const handleResizeStopCallback = useCallback(
    (...props) => {
      updateColumnsWidth(props[2].getClientRects()[0].width);
    },
    [sidebarWidth]
  );

  const activeFiltersConditions = useMemo(() => filters.filter((f, i) => activeFilters[i]).map(f => f.condition), [
    filters,
    activeFilters
  ]);

  return (
    <div className="root">
      <ResizableWrapper
        onResizeStop={handleResizeStopCallback}
        onResize={handleResizeCallback}
        sidebarWidth={sidebarWidth}
        maxWidth="50%"
      >
        <Drawer>
          <div className="pl-2">
            <HamburgerMenu variant={VARIANTS.temporary} liteBackground />
          </div>
          {!noSearch && <SidebarSearch setParentSearch={setSearch} smallIcons/>}
          {Boolean(filters.length) && (
            <FiltersList filters={filters} activeFilters={activeFilters} setActveFilters={setActveFilters}/>
          )}
          <SideBar search={search} activeFiltersConditions={activeFiltersConditions}/>
        </Drawer>
      </ResizableWrapper>

      <div className={clsx("appFrame", appFrameClass)}>
        <LoadingIndicator/>
        {AppFrame ? <AppFrame routes={routes}/>
          : (
            <Routes>
              {routes.map((route, index) => (
                <Route key={index} path={getRelativePath(route.path)} element={<route.main/>}/>
              ))}
            </Routes>
          )}
      </div>
    </div>
  );
};

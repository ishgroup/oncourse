import PaletteIcon from '@mui/icons-material/PaletteOutlined';
import LogoutIcon from '@mui/icons-material/PowerSettingsNewOutlined';
import { Grid, MenuItem, Typography } from '@mui/material';
import Button from '@mui/material/Button';
import IconButton from '@mui/material/IconButton';
import Menu from '@mui/material/Menu';
import ToggleButton from '@mui/material/ToggleButton';
import ToggleButtonGroup from '@mui/material/ToggleButtonGroup';
import Tooltip from '@mui/material/Tooltip';
import useMediaQuery from '@mui/material/useMediaQuery';
import $t from '@t';
import { makeAppStyles, ShowConfirmCaller } from 'ish-ui';
import React, { useEffect, useState } from 'react';
import { Dispatch } from 'redux';
import { IAction } from '../../../common/actions/IshAction';
import instantFetchErrorHandler from '../../../common/api/fetch-errors-handlers/InstantFetchErrorHandler';
import HamburgerMenu from '../../../common/components/layout/swipeable-sidebar/components/HamburgerMenu';
import { VARIANTS } from '../../../common/components/layout/swipeable-sidebar/utils';
import { useAppSelector } from '../../../common/utils/hooks';
import { LSRemoveItem } from '../../../common/utils/storage';
import {
  APP_BAR_HEIGHT,
  APPLICATION_THEME_STORAGE_NAME,
  DASHBOARD_ACTIVITY_STORAGE_NAME
} from '../../../constants/Config';
import { getSystemUserData } from '../../login/actions';
import { ThemeContext } from '../../ThemeContext';
import type { DashboardLayout } from '../Dashboard';
import { COMPACT_DASHBOARD_QUERY } from '../pilot';
import DashboardService from '../services/DashboardService';

const useStyles = makeAppStyles()(theme => ({
  appBar: {
    backgroundColor: theme.palette.background.default,
    height: APP_BAR_HEIGHT,
    padding: theme.spacing(0, 3),
    position: "absolute",
    width: "100%",
    display: "flex",
    flexDirection: "column",
    left: "auto",
    right: 0,
  },
  toolBar: {
    display: "flex",
    alignItems: "center",
    flex: 1,
    borderBottom: `1px solid ${theme.palette.divider}`
  },
  toolBarButton: {
    color: theme.addButtonColor.color
  },
  upgradeButton: {
    color: theme.palette.primary.contrastText,
    borderColor: theme.palette.primary.contrastText,
    margin: theme.spacing(0, 2)
  },
  layoutToggle: {
    alignSelf: "center",
    marginRight: theme.spacing(1)
  }
}));

interface Props {
  upgradePlanLink: any;
  setPreferencesTheme: any;
  openConfirm: ShowConfirmCaller;
  dispatch: Dispatch<IAction>
  drawerOpened: boolean;
  layout: DashboardLayout;
  onLayoutChange?: (layout: DashboardLayout) => void;
}

const DashboardHeader = (
  {
    upgradePlanLink,
    setPreferencesTheme,
    openConfirm,
    dispatch,
    drawerOpened,
    layout,
    onLayoutChange,
  }: Props
) => {
  const { classes } = useStyles();
  const compactViewport = useMediaQuery(COMPACT_DASHBOARD_QUERY);
  const compactPreview = onLayoutChange && layout === 'new' && compactViewport;

  const [themeMenu, setThemeMenu] = useState();

  const themeMenuOpen = e => {
    setThemeMenu(e.currentTarget);
  };

  const themeMenuClose = () => {
    setThemeMenu(null);
  };

  const logout = () => {
    LSRemoveItem(APPLICATION_THEME_STORAGE_NAME);
    LSRemoveItem(DASHBOARD_ACTIVITY_STORAGE_NAME);

    DashboardService.logout()
      .then(() => {
        window.open("/login", "_self");
      })
      .catch(err => instantFetchErrorHandler(dispatch, err));
  };

  const toggleConfirm = () => {
    openConfirm({ onConfirm: logout, confirmMessage: "Do you want to logout?", confirmButtonText: "Yes" });
  };

  const systemUser = useAppSelector(state => state.systemUser);

  useEffect(() => {
    dispatch(getSystemUserData());
  }, []);
    
  return (
    <header className={classes.appBar}>
      <div className={classes.toolBar}>
        {!drawerOpened && (
          <HamburgerMenu variant={compactPreview ? VARIANTS.temporary : VARIANTS.persistent} />
        )}
        <Grid container sx={{ alignContent: 'center', justifyContent: 'end', flex: 1, minWidth: compactPreview ? 0 : undefined, flexWrap: compactPreview ? 'nowrap' : undefined }}>
          <Grid size={compactPreview ? 'grow' : 6} container sx={{ justifyContent: 'start', alignContent: 'center', minWidth: compactPreview ? 0 : undefined }}>
            <Typography variant="subtitle2" color="textSecondary" noWrap>
              {$t('welcome_back')}
              {" "}
              {systemUser?.firstName}
            </Typography>
          </Grid>
          <Grid size={compactPreview ? 'auto' : 6} container sx={{ justifyContent: 'end', alignContent: 'center' }}>
            {upgradePlanLink && (
            <Button
              target="_blank"
              variant="outlined"
              href={upgradePlanLink}
              className={classes.upgradeButton}
              classes={{
                      root: classes.upgradeButton
                    }}
            >
              {$t('upgrade_to_oncourse_pro')}
            </Button>
                )}

            {onLayoutChange && (
              <ToggleButtonGroup
                aria-label={$t('dashboard_layout')}
                className={classes.layoutToggle}
                exclusive
                size="small"
                value={layout}
                onChange={(_, value: DashboardLayout | null) => {
                  if (value) onLayoutChange(value);
                }}
              >
                <ToggleButton value="current">{$t('dashboard_current_layout')}</ToggleButton>
                <ToggleButton value="new">{$t('dashboard_new_layout')}</ToggleButton>
              </ToggleButtonGroup>
            )}

            <Tooltip title={$t('change_theme')} disableFocusListener>
              <IconButton
                onClick={themeMenuOpen}
                aria-owns={themeMenu ? "theme-menu" : null}
                className={classes.toolBarButton}
              >
                <PaletteIcon />
              </IconButton>
            </Tooltip>
            <ThemeContext.Consumer>
              {({ themeHandler, themeName }) => (
                <Menu
                  id="theme-menu"
                  anchorEl={themeMenu}
                  open={Boolean(themeMenu)}
                  onClose={themeMenuClose}
                >
                  <MenuItem
                    id="default"
                    onClick={() => {
                      themeMenuClose();
                      themeHandler("default");
                      setPreferencesTheme("default");
                    }}
                    selected={themeName === "default"}
                  >
                    {$t('light_theme')}
                  </MenuItem>
                  <MenuItem
                    id="dark"
                    onClick={() => {
                      themeMenuClose();
                      themeHandler("dark");
                      setPreferencesTheme("dark");
                    }}
                    selected={themeName === "dark"}
                  >
                    {$t('dark_theme')}
                  </MenuItem>
                  <MenuItem
                    id="monochrome"
                    onClick={() => {
                          themeMenuClose();
                          themeHandler("monochrome");
                          setPreferencesTheme("monochrome");
                        }}
                    selected={themeName === "monochrome"}
                  >
                    {$t('monochrome_theme')}
                  </MenuItem>
                  <MenuItem
                    id="highcontrast"
                    onClick={() => {
                          themeMenuClose();
                          themeHandler("highcontrast");
                          setPreferencesTheme("highcontrast");
                        }}
                    selected={themeName === "highcontrast"}
                  >
                    {$t('high_contrast_theme')}
                  </MenuItem>
                </Menu>
                  )}
            </ThemeContext.Consumer>
            <Tooltip title={$t('logout')}>
              <IconButton
                onClick={toggleConfirm}
                className={classes.toolBarButton}
              >
                <LogoutIcon />
              </IconButton>
            </Tooltip>
          </Grid>
        </Grid>
      </div>
    </header>
  );
};

export default DashboardHeader;

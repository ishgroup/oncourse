/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowOutwardRounded from '@mui/icons-material/ArrowOutwardRounded';
import CalendarMonthOutlined from '@mui/icons-material/CalendarMonthOutlined';
import SchoolOutlined from '@mui/icons-material/SchoolOutlined';
import ShoppingCartOutlined from '@mui/icons-material/ShoppingCartOutlined';
import { Box, Link, Typography } from '@mui/material';
import { alpha } from '@mui/material/styles';
import $t from '@t';
import React, { useEffect } from 'react';
import { Dispatch } from 'redux';
import { checkPermissions } from '../../../../../common/actions';
import { IAction } from '../../../../../common/actions/IshAction';
import { AccessState } from '../../../../../common/reducers/accessReducer';
import { pilotNavigationLinkSx, pilotPanelSx } from '../../../../../common/styles/workspaceStyles';

const CREATE_CLASS_PATH = '/a/v1/list/entity/courseClass';
const CLASS_LIST_PATH = '/a/v1/list/plain?entity=CourseClass';
const CONTACT_LIST_PATH = '/a/v1/list/plain?entity=Contact';
const CREATE_CONTACT_PATH = '/a/v1/list/entity/contact';
const ENROLMENT_PERMISSION = 'ENROLMENT_CREATE';

interface Props {
  access: AccessState;
  dispatch: Dispatch<IAction>;
}

const DashboardQuickActions = ({ access, dispatch }: Props) => {
  useEffect(() => {
    dispatch(checkPermissions({ path: CREATE_CLASS_PATH, method: 'POST' }));
    dispatch(checkPermissions({ path: CREATE_CONTACT_PATH, method: 'POST' }));
    dispatch(checkPermissions({ keyCode: ENROLMENT_PERMISSION }));
  }, [dispatch]);

  const actions = [
    {
      available: access[ENROLMENT_PERMISSION] === true,
      href: '/checkout?guided=1',
      title: $t('dashboard_quick_enrol'),
      detail: $t('dashboard_quick_enrol_detail'),
      Icon: ShoppingCartOutlined,
      featured: true
    },
    {
      available: access[CLASS_LIST_PATH]?.['GET'] && access[CREATE_CLASS_PATH]?.['POST'],
      href: '/class/new',
      title: $t('dashboard_create_class'),
      detail: $t('dashboard_create_class_detail'),
      Icon: CalendarMonthOutlined
    },
    {
      available: access[CONTACT_LIST_PATH]?.['GET'],
      href: '/contact?filter=@Students',
      title: $t('students'),
      detail: $t('dashboard_students_detail'),
      Icon: SchoolOutlined,
      relatedLinks: [
        { href: '/contact', label: $t('dashboard_find_contact') },
        ...(access[CREATE_CONTACT_PATH]?.['POST'] === true
          ? [{ href: '/contact/new?student=1', label: $t('dashboard_create_student') }]
          : [])
      ]
    }
  ].filter(action => action.available);

  if (!actions.length) return null;

  return (
    <Box component="section" aria-labelledby="dashboard-quick-actions" sx={{ mb: 3 }}>
      <Typography id="dashboard-quick-actions" component="h2" sx={{ fontSize: '1rem', fontWeight: 700, mb: 1.5 }}>
        {$t('dashboard_quick_actions')}
      </Typography>
      <Box
        sx={{
          display: 'grid',
          gap: 1.5,
          gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 15rem), 1fr))'
        }}
      >
        {actions.map(({ href, title, detail, Icon, featured, relatedLinks }) => (
          <Box
            key={href}
            sx={theme => ({
              ...pilotPanelSx,
              display: 'flex',
              flexDirection: 'column',
              border: `1px solid ${featured ? alpha(theme.palette.secondary.main, .45) : theme.palette.divider}`,
              backgroundColor: featured ? alpha(theme.palette.secondary.main, .08) : theme.palette.background.paper
            })}
          >
            <Link
              href={href}
              target="_blank"
              rel="noopener"
              color="inherit"
              underline="none"
              sx={theme => ({
                display: 'flex', flex: '1 1 auto', alignItems: 'center', gap: 1.5,
                minHeight: 80, px: 2, py: 1.5, borderRadius: 'inherit',
                ...(relatedLinks && { borderBottomLeftRadius: 0, borderBottomRightRadius: 0 }),
                '&:hover': { backgroundColor: alpha(theme.palette.secondary.main, .12) },
                '&:focus-visible': { outline: `2px solid ${theme.palette.secondary.main}`, outlineOffset: 2 }
              })}
            >
              <Box sx={theme => ({
                width: 42,
                height: 42,
                display: 'grid',
                placeItems: 'center',
                flexShrink: 0,
                borderRadius: 2,
                color: 'text.primary',
                backgroundColor: alpha(theme.palette.secondary.main, featured ? .20 : .12)
              })}>
                <Icon aria-hidden fontSize="small" />
              </Box>
              <Box sx={{ flex: 1, minWidth: 0 }}>
                <Typography component="span" sx={{ display: 'block', fontWeight: 700 }}>{title}</Typography>
                <Typography component="span" sx={{ display: 'block', color: 'text.secondary', fontSize: '.8125rem' }}>
                  {detail}
                </Typography>
              </Box>
              <ArrowOutwardRounded aria-hidden sx={{ color: 'text.secondary', fontSize: '1rem' }} />
            </Link>
            {relatedLinks && (
              <Box sx={{
                display: 'flex', alignItems: 'center', flexWrap: 'wrap', columnGap: 1.75,
                px: 2, py: .25, borderTop: 1, borderColor: 'divider'
              }}>
                {relatedLinks.map(link => (
                  <Link key={link.href} href={link.href} target="_blank" rel="noopener" color="secondary" underline="hover"
                    sx={pilotNavigationLinkSx}>
                    {link.label}
                  </Link>
                ))}
              </Box>
            )}
          </Box>
        ))}
      </Box>
    </Box>
  );
};

export default DashboardQuickActions;

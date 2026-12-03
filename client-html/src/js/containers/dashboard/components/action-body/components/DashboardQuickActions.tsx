/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import ArrowOutwardRounded from '@mui/icons-material/ArrowOutwardRounded';
import CalendarMonthOutlined from '@mui/icons-material/CalendarMonthOutlined';
import SchoolOutlined from '@mui/icons-material/SchoolOutlined';
import ShoppingCartOutlined from '@mui/icons-material/ShoppingCartOutlined';
import { Box, Button, Link, Stack, Typography } from '@mui/material';
import $t from '@t';
import React, { useEffect } from 'react';
import { Dispatch } from 'redux';
import { checkPermissions } from '../../../../../common/actions';
import { IAction } from '../../../../../common/actions/IshAction';
import { AccessState } from '../../../../../common/reducers/accessReducer';
import { pilotNavigationLinkSx, pilotSectionSx, pilotSectionTitleSx } from '../../../../../common/styles/workspaceStyles';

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
      Icon: ShoppingCartOutlined,
      featured: true
    },
    {
      available: access[CLASS_LIST_PATH]?.['GET'] && access[CREATE_CLASS_PATH]?.['POST'],
      href: '/class/new',
      title: $t('dashboard_create_class'),
      Icon: CalendarMonthOutlined
    },
    {
      available: access[CONTACT_LIST_PATH]?.['GET'],
      href: '/contact?filter=@Students',
      title: $t('students'),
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
    <Box component="section" aria-labelledby="dashboard-quick-actions" sx={pilotSectionSx}>
      <Typography id="dashboard-quick-actions" component="h3" sx={{ ...pilotSectionTitleSx, mb: 1.5 }}>
        {$t('dashboard_quick_actions')}
      </Typography>
      <Stack spacing={1}>
        {actions.map(({ href, title, Icon, featured, relatedLinks }) => (
          <Box key={href}>
            <Button
              href={href}
              target="_blank"
              rel="noopener"
              color="secondary"
              variant={featured ? 'contained' : 'outlined'}
              startIcon={<Icon aria-hidden fontSize="small" />}
              endIcon={<ArrowOutwardRounded aria-hidden fontSize="small" />}
              fullWidth
              sx={{ justifyContent: 'flex-start', '& .MuiButton-endIcon': { ml: 'auto' } }}
            >
              {title}
            </Button>
            {relatedLinks && (
              <Box sx={{
                display: 'flex', alignItems: 'center', flexWrap: 'wrap', columnGap: 1.75, px: .5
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
      </Stack>
    </Box>
  );
};

export default DashboardQuickActions;

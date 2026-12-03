/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Box, Stack } from '@mui/material';
import Loadable from '@react-loadable/revised';
import React from 'react';
import Loading from '../../../../common/components/progress/Loading';
import { GippslandAdminTheme } from '../../../../common/styles/GippslandAdminTheme';
import { workspaceContentWidth } from '../../../../common/styles/workspaceStyles';
import { PilotHomeLink } from './PilotHomeLink';

const ClassWorkspace = Loadable({
  loader: () => import(/* webpackChunkName: "gippsland-class-workspace" */ './ClassWorkspace'),
  loading: Loading
});

const FundingWorkspace = Loadable({
  loader: () => import(/* webpackChunkName: "gippsland-funding-workspace" */ './FundingWorkspace'),
  loading: Loading
});

interface Props {
  match: { params: { resource: 'class' | 'class-record' | 'funding'; id?: string } };
}

export default function PilotWorkspace({ match: { params } }: Props) {
  const id = params.id === undefined ? undefined : /^\d+$/.test(params.id) ? Number(params.id) : Number.NaN;

  return (
    <GippslandAdminTheme>
      {params.resource === 'funding' ? (
        <Box component="main" sx={{ width: '100%', height: '100vh', overflowY: 'auto', bgcolor: 'background.default' }}>
          <Stack spacing={3} sx={{ p: { xs: 2, md: 4 }, maxWidth: workspaceContentWidth, mx: 'auto' }}>
            <PilotHomeLink sx={{ alignSelf: 'flex-start' }} />
            <FundingWorkspace enrolmentId={id} />
          </Stack>
        </Box>
      ) : <ClassWorkspace classId={id} managesClass={params.resource === 'class-record'} />}
    </GippslandAdminTheme>
  );
}

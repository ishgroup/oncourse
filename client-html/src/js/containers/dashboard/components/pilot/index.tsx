/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import Loadable from '@react-loadable/revised';
import React from 'react';
import Loading from '../../../../common/components/progress/Loading';

const ClassWorkspace = Loadable({
  loader: () => import(/* webpackChunkName: "gippsland-class-workspace" */ './ClassWorkspace'),
  loading: Loading
});

const FundingWorkspace = Loadable({
  loader: () => import(/* webpackChunkName: "gippsland-funding-workspace" */ './FundingWorkspace'),
  loading: Loading
});

interface Props {
  match: { params: { resource: 'class' | 'funding'; id?: string } };
}

export default function PilotWorkspace({ match: { params } }: Props) {
  const id = params.id === undefined ? undefined : Number(params.id);

  return params.resource === 'class' ? <ClassWorkspace classId={id} /> : <FundingWorkspace enrolmentId={id} />;
}

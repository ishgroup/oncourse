/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import $t from '@t';
import * as React from 'react';
import { useNavigate } from 'react-router-dom';
import CatalogWithSearch from '../../common/components/layout/catalog/CatalogWithSearch';
import { useAppSelector } from '../../common/utils/hooks';

export const ChecklistsCatalog = () => {
  const navigate = useNavigate();
  const allChecklists = useAppSelector(state => state.tags.allChecklists);

  const onOpen = id => {
    navigate(`/tags/checklist/${id}`);
  };

  const onClickNew = () => {
    navigate("/tags/checklist/new");
  };

  return (
    <CatalogWithSearch
      items={allChecklists}
      title={$t('checklists')}
      itemsListTitle="Checklists"
      onOpen={onOpen}
      customAddNew={onClickNew}
    />
  );
};

export default ChecklistsCatalog;
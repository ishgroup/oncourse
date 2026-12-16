import $t from '@t';
import * as React from 'react';
import { useNavigate } from 'react-router-dom';
import CatalogWithSearch from '../../common/components/layout/catalog/CatalogWithSearch';
import { useAppSelector } from '../../common/utils/hooks';

export const TagsCatalog = () => {
  const navigate = useNavigate();
  const allTags = useAppSelector(state => state.tags.allTags);
  
  const onOpen = id => {
    navigate(`/tags/tagGroup/${id}`);
  };

  const onClickNew = () => {
    navigate("/tags/tagGroup/new");
  };

  return (
    <CatalogWithSearch
      items={allTags}
      title={$t('tag_groups')}
      itemsListTitle="Tag groups"
      onOpen={onOpen}
      customAddNew={onClickNew}
    />
  );
};

export default TagsCatalog;
/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { DataResponse, EmailTemplate, Filter, Script, SearchQuery } from '@api/model';
import { AnyArgFunction, BooleanArgFunction, NoArgFunction, ShowConfirmCaller } from 'ish-ui';
import React, { ReactElement } from 'react';
import { Dispatch } from 'redux';
import { FormErrors, FormSubmitHandler, InjectedFormProps } from 'redux-form';
import { LIST_URL_QUERY_PARAMS } from '../../common/components/list-view/utils/listSearchUtils';
import { CustomTableModelName, EntityName } from '../entities/common';
import { FormMenuTag } from '../tags';
import { MessageData } from './Message';

export interface CoreFilter extends Filter {
  active?: boolean;
  customLabel?: () => React.ReactNode;
}

export interface FilterGroup {
  title?: string;
  filters: CoreFilter[];
}

export interface FindRelatedItem {
  title: string;
  list?: string;
  expression?: string;
  customExpression?: AnyArgFunction<string, string>;
  destination?: string;
  items?: FindRelatedItem[];
}

export interface SavingFilterState {
  aqlSearch: string;
  isPrivate: boolean;
}

export interface CogwhelAdornmentProps {
  closeMenu: NoArgFunction;
  menuItemClass: string;
  searchQuery: string;
  selection: string[];
  showConfirm: ShowConfirmCaller;
  onCreate: NoArgFunction;
  entity: EntityName;
  showBulkEditDrawer: boolean;
  toggleBulkEditDrawer: NoArgFunction;
  records: DataResponse;
}

export interface ListState {
  menuTags: FormMenuTag[];
  checkedChecklists?: FormMenuTag[];
  uncheckedChecklists?: FormMenuTag[];
  menuTagsLoaded?: boolean;
  filterGroups: FilterGroup[];
  filterGroupsLoaded?: boolean;
  records: DataResponse;
  plainRecords: DataResponse;
  editRecord: any;
  fetching: boolean;
  editRecordFetching: boolean;
  showColoredDots: boolean;
  selection: string[];
  search?: string;
  // current filters state
  searchQuery?: SearchQuery;
  searchError?: boolean;
  userAQLSearch?: string;
  customTableModel?: CustomTableModelName;
  savingFilter?: SavingFilterState;
  scripts?: Script[];
  emailTemplates?: EmailTemplate[];
  emailTemplatesWithKeyCode?: EmailTemplate[];
  fullScreenEditView?: boolean;
  recepients?: MessageData;
}

export type PilotEditor = 'class' | 'student';

export interface EditViewContainerProps<E = any> extends Partial<InjectedFormProps> {
  classes?: any;
  EditViewContent: React.FunctionComponent<EditViewProps>;
  hasSelected: boolean;
  creatingNew: boolean;
  customTableModel: CustomTableModelName;
  pending?: boolean;
  values?: E;
  fullScreenEditView?: any;
  toogleFullScreenEditView: BooleanArgFunction;
  dispatch?: Dispatch<any>;
  rootEntity: EntityName;
  showConfirm: ShowConfirmCaller;
  manualLink?: any;
  isNested?: boolean;
  match?: any;
  nameCondition?: AnyArgFunction;
  updateCaption?: (arg: string) => React.Component;
  threeColumn?: boolean;
  syncErrors?: any;
  disabledSubmitCondition?: boolean;
  hideTitle?: boolean;
  getPilotEditor?: (initialValues: E | undefined, creatingNew: boolean) => PilotEditor | undefined;
  pilotEditor?: PilotEditor;
  onPilotHome?: NoArgFunction;
  submitErrors?: Record<string, string>;
  onStudentEnrolSubmit?: FormSubmitHandler<E>;
  canEnrolStudent?: boolean;
}

export type ClassCreationStep = 'details' | 'setup' | 'review';

export interface ClassCreationGuide {
  step: ClassCreationStep;
  showDetailsErrors: boolean;
  submitErrors?: Record<string, string>;
  onStepChange: (step: ClassCreationStep) => void;
  onUseStandardForm: () => void;
}

export interface EditViewProps<V = any> extends Omit<Partial<InjectedFormProps<V>>, 'asyncValidate'> {
  manualLink: string;
  rootEntity: EntityName;
  isNew: boolean;
  values: V;
  dispatch: any;
  showConfirm: ShowConfirmCaller;
  onScroll?: AnyArgFunction;
  twoColumn?: boolean;
  isNested?: boolean;
  onCloseClick?: AnyArgFunction;
  syncErrors?: FormErrors<V>;
  tabIndex?: number;
  expanded?: number[];
  setExpanded?: (arg: number[] | ((arg: number[]) => void)) => void;
  toogleFullScreenEditView?: BooleanArgFunction;
  asyncValidate?: (field: string, value: any, trigger: "change" | "blur") => any;
  classCreationGuide?: ClassCreationGuide;
  pilotEditor?: PilotEditor;
  studentCreateAction?: React.ReactNode;
}

export type ListAqlMenuItemsRenderer = (content: React.ReactNode, rowData: any, searchValue: string) => void;

export interface GetRecordsArgs {
  entity: string;
  viewAll?: boolean;
  listUpdate?: boolean;
  savedID?: any;
  ignoreSelection?: boolean;
  stopIndex?: number;
  resolve?: AnyArgFunction;
  tableModel?: string;
}

/**
 * Every field is optional: only the parts of the query that actually changed are sent, the rest
 * is left untouched by the reducer. That is what makes two changes in the same tick safe.
 */

export type ListUrlQueryParam = typeof LIST_URL_QUERY_PARAMS[number];

export type ListUrlQuery = Record<ListUrlQueryParam, string>;

export interface ListQueryPayload {
  entity: EntityName;
  search?: string;
  userAQLSearch?: string;
  filterGroups?: FilterGroup[];
  menuTags?: FormMenuTag[];
  checkedChecklists?: FormMenuTag[];
  uncheckedChecklists?: FormMenuTag[];
}

export interface CustomColumnFormats {
  [column: string]: (value: any, row?: any, columns?: any) => string | ReactElement;
}

export type FilterScriptsBy = Record<string, {
  ids: string[];
  scripts: Script[];
}>

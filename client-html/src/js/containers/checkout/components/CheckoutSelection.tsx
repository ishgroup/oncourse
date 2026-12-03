/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { CheckoutSaleRelation, ColumnWidth } from '@api/model';
import Button from '@mui/material/Button';
import Typography from '@mui/material/Typography';
import $t from '@t';
import clsx from 'clsx';
import { debounce } from 'es-toolkit/compat';
import { AppTheme, NoArgFunction, ResizableWrapper, ShowConfirmCaller } from 'ish-ui';
import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { connect, useStore } from 'react-redux';
import { Dispatch } from 'redux';
import { change, getFormValues, initialize, isDirty, isInvalid, reduxForm } from 'redux-form';
import { withStyles } from 'tss-react/mui';
import { closeDrawer, FETCH_FINISH, openDrawer, showConfirm } from '../../../common/actions';
import {
  clearCommonPlainRecords,
  getCommonPlainRecords,
  setCommonPlainSearch
} from '../../../common/actions/CommonPlainRecordsActions';
import AppBarContainer from '../../../common/components/layout/AppBarContainer';
import Drawer from '../../../common/components/layout/Drawer';
import { setListEditRecord } from '../../../common/components/list-view/actions';
import LoadingIndicator from '../../../common/components/progress/LoadingIndicator';
import { useAppSelector } from '../../../common/utils/hooks';
import { latestActivityStorageHandler } from '../../../common/utils/storage';
import uniqid from '../../../common/utils/uniqid';
import { PLAIN_LIST_MAX_PAGE_SIZE } from '../../../constants/Config';
import history from '../../../constants/History';
import {
  CheckoutContact,
  CheckoutCourse,
  CheckoutCourseClass,
  CheckoutItem,
  CheckoutSummary
} from '../../../model/checkout';
import { CheckoutFundingInvoice } from '../../../model/checkout/fundingInvoice';
import { EditViewProps } from '../../../model/common/ListView';
import { State } from '../../../reducers/state';
import { PILOT_HOME_PATH } from '../../dashboard/components/pilot/PilotHomeLink';
import { classWorkspacePath } from '../../dashboard/pilot';
import {
  getContactsConcessionTypes,
  getContactsRelationTypes,
  getContactsTaxTypes,
  getContactTags
} from '../../entities/contacts/actions';
import { studentInitial } from '../../entities/contacts/components/ContactsGeneral';
import { ContactInitial } from '../../entities/contacts/Contacts';
import { getContactFullName } from '../../entities/contacts/utils';
import { pilotStudentRecordLink } from '../../entities/contacts/utils/studentEnrolment';
import { getCountries, getLanguages, updateColumnsWidth } from '../../preferences/actions';
import {
  addContact,
  addItem,
  checkoutUpdateRelatedItems,
  removeContact,
  removeItem,
  updateClassItem,
  updateContact
} from '../actions';
import { checkoutClearContactEditRecord, checkoutGetContact, getRelatedContacts } from '../actions/checkoutContact';
import { checkoutClearPaymentStatus, checkoutGetActivePaymentMethods } from '../actions/checkoutPayment';
import { checkoutUpdateSummaryClassesDiscounts } from '../actions/checkoutSummary';
import {
  checkoutClearCourseClassList,
  checkoutGetClassPaymentPlans,
  checkoutGetMembership,
  checkoutGetProduct,
  checkoutGetVoucher,
  clearCheckoutItemRecord
} from '../actions/chekoutItem';
import {
  CHECKOUT_CONTACT_COLUMNS,
  CHECKOUT_MEMBERSHIP_COLUMNS,
  CHECKOUT_PRODUCT_COLUMNS,
  CHECKOUT_VOUCHER_COLUMNS,
  CheckoutCurrentStep,
  CheckoutCurrentStepType,
  CheckoutPage,
  CheckoutPageType,
  titles
} from '../constants';
import CheckoutService from '../services/CheckoutService';
import {
  checkoutCourseMap,
  checkoutProductMap,
  checkoutVoucherMap,
  getCheckoutCurrentStep,
  processCheckoutContactId,
  processCheckoutCourseClassId,
  processCheckoutEnrolmentId,
  processCheckoutInvoiceId,
  processCheckoutLeadId,
  processCheckoutSale,
  processCheckoutStripePaymentRedirect,
  processCheckoutWaitingListIds,
  processChekoutCartIds
} from '../utils';
import { isFreeStudentBooking, parseCheckoutRecordId } from '../utils/guidedStudent';
import CheckoutAppBar from './CheckoutAppBar';
import CheckoutSectionExpandableRenderer from './CheckoutSectionExpandableRenderer';
import CheckoutContactEditView, { CHECKOUT_CONTACT_EDIT_VIEW_FORM_NAME } from './contact/CheckoutContactEditView';
import CheckoutContactSearch from './contact/CheckoutContactSearch';
import EnrolContactListView from './contact/EnrolContactListView';
import CheckoutFundingInvoiceForm from './fundingInvoice/CheckoutFundingInvoiceForm';
import { CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM } from './fundingInvoice/CheckoutFundingInvoiceSummaryList';
import CheckoutFundingThisInvoice from './fundingInvoice/CheckoutFundingThisInvoice';
import {
  GuidedBookingContext, GuidedBookingPrompt, GuidedCheckoutHeader, GuidedCheckoutLayout, GuidedCheckoutStage,
  GuidedStudentBookingNotice
} from './GuidedCheckout';
import HeaderField from './HeaderField';
import CheckoutItemView from './items/components/CheckoutItemView';
import { CHECKOUT_ITEM_EDIT_VIEW_FORM } from './items/components/CkecoutItemViewForm';
import EnrolCourseClassView from './items/components/EnrolCourseClassView';
import SelectedItemRenderer from './items/components/SelectedItemRenderer';
import EnrolItemListView from './items/EnrolItemListView';
import CheckoutPaymentPage from './payment/CheckoutPaymentPage';
import CheckoutPaymentHeaderField from './payment/components/CheckoutPaymentHeaderField';
import PrefilledClassBooking from './PrefilledClassBooking';
import CheckoutSummaryComp from './summary/CheckoutSummary';
import CheckoutSummaryHeaderField from './summary/CheckoutSummaryHeaderField';
import { CHECKOUT_SUMMARY_FORM as SUMMARRY_FORM } from './summary/CheckoutSummaryList';
import CheckoutPromoCodesHeaderField from './summary/promocode/CheckoutPromoCodesHeaderField';

export const CHECKOUT_SELECTION_FORM_NAME: string = "CHECKOUT_SELECTION_FORM";
const SIDEBAR_DEFAULT_WIDTH: number = 320;

const styles = (theme: AppTheme) => ({
  sideBar: {
    [theme.breakpoints.up("md")]: {
      paddingRight: 0,
      borderRight: 0
    }
  },
  drawerPaper: {
    [theme.breakpoints.up("md")]: {
      overflowX: "hidden",
      "&::after": {
        content: "''",
        position: "absolute",
        top: 0,
        right: 0,
        bottom: 0,
        borderRight: `1px solid ${theme.palette.divider}`,
        zIndex: -1
      }
    }
  },
  fieldCardRoot: {
    overflow: "visible",
    border: `1px solid ${theme.palette.divider}`
  },
  headerRoot: {
    background: "transparent"
  },
  contentRoot: {
    "&:last-child": {
      padding: 0
    }
  },
  guidedWorkspace: {
    display: 'flex',
    flexDirection: 'column',
    height: '100vh',
    flex: '1 1 0',
    minHeight: 0,
    minWidth: 0,
    overflow: 'hidden'
  },
  guidedBody: {
    flex: '1 1 0',
    minHeight: 0,
    minWidth: 0,
    overflow: 'hidden',
    '& > .root': { height: '100%' }
  },
  guidedPanel: {
    position: 'relative',
    // Anchor the native fixed titles below the guided checkout header.
    contain: 'layout',
    flex: '1 1 0',
    height: '100%',
    minWidth: 0,
    '& > *, & .root, & .appFrame': {
      height: '100%',
      minHeight: 0
    },
    '& .appBarContainer': {
      height: `calc(100% - ${theme.spacing(8)})`
    }
  },
  prefilledSearch: {
    '& .MuiCardContent-root:last-child': { padding: 0 }
  }
});

interface Props extends Partial<EditViewProps> {
  openSidebarDrawer?: () => void;
  updateColumnsWidth?: (columnsWidth: ColumnWidth) => void;
  classes?: any;
  value?: any;
  contactEditRecord?: any;
  showConfirm?: ShowConfirmCaller;
  selectedContacts?: CheckoutContact[];
  addSelectedContact?: (contact: any) => void;
  removeContact?: (index: number) => void;
  updateContact?: (contact: any, id: number) => void;
  contacts?: any[];
  getContactRecord?: (id: string) => void;
  onContactInit?: () => void;
  contactsSearch?: any;
  contactsLoading?: boolean;
  contactsRowsCount?: number;
  resetContactEditView?: NoArgFunction;
  isContactEditViewDirty?: boolean;
  courses?: any[];
  getCourses?: any;
  products?: any[];
  getProducts?: any;
  vouchers?: any[];
  getVouchers?: any;
  membershipProducts?: any[];
  getMembershipProducts?: any;
  selectedItems?: CheckoutItem[];
  addSelectedItem?: (item: any) => void;
  removeItem?: (itemId: number, itemType: string) => void;
  onChangeStep?: (step: CheckoutCurrentStepType) => void;
  checkoutStep?: number;
  itemEditRecord?: any;
  getMemberShipRecord?: (item: any) => void;
  getProductRecord?: (id: string) => void;
  getVoucherRecord?: (item: any) => void;
  clearItemRecord?: () => void;
  getActivePaymentMethods?: () => void;
  clearContactsSearch?: NoArgFunction;
  getRelatedContacts?: (search: string) => void;
  relatedContacts?: any[];
  checkoutClearCourseClassList?: NoArgFunction;
  checkoutUpdateSummaryClassesDiscounts?: NoArgFunction;
  paymentProcessStatus?: any;
  onCheckoutClearPaymentStatus?: () => void;
  updateSelectedClass?: any;
  getClassPaymentPlans?: any;
  hasErrors?: boolean;
  summarryInvalid?: boolean;
  fundingInvoiceInvalid?: boolean;
  finalTotal?: number;
  summary?: CheckoutSummary;
  fundingInvoiceValues?: {
    fundingInvoices: CheckoutFundingInvoice[];
  };
  salesRelations?: CheckoutSaleRelation[];
  guided?: boolean;
  hasEnrolmentPermission?: boolean;
  enrolmentPermissionPending?: boolean;
  paymentBusy?: boolean;
}

const createConfirmMessage = "Please first save or cancel the new contact you are creating.";

const parseContactSearch = (search: string) => {
  const contact = {
    firstName: null,
    lastName: null
  };

  const searchName = search.length > 0 ? search.replace(/[~"]/g, "").trim() : "";

  if (!searchName) return contact;

  const separator = searchName.indexOf(',');

  if (separator >= 0) {
    contact.firstName = (searchName.slice(separator + 1)).trim();
    contact.lastName = (searchName.slice(0, separator)).trim();
  } else {
    const searchPart = searchName.split(" ");
    if (searchPart.length > 0) {
      contact.firstName = (searchPart.slice(0, -1)).length ? (searchPart.slice(0, -1)).join(" ").trim() : null;
      contact.lastName = (searchPart.slice(searchPart.length - 1)).join("").trim();
    } else {
      contact.firstName = null;
      contact.lastName = (searchName).trim();
    }
  }

  return contact;
};

const CheckoutSelectionForm = React.memo<Props>(props => {
  const {
    openSidebarDrawer,
    form,
    dispatch,
    reset,
    updateColumnsWidth,
    classes,
    handleSubmit,
    value,
    contactEditRecord,
    showConfirm,
    getContactRecord,
    selectedContacts,
    addSelectedContact,
    removeContact,
    updateContact,
    contacts,
    onContactInit,
    contactsSearch,
    resetContactEditView,
    isContactEditViewDirty,
    courses,
    getCourses,
    products,
    getProducts,
    vouchers,
    getVouchers,
    membershipProducts,
    getMembershipProducts,
    selectedItems,
    addSelectedItem,
    removeItem,
    onChangeStep,
    checkoutStep,
    contactsLoading,
    itemEditRecord,
    getMemberShipRecord,
    getProductRecord,
    getVoucherRecord,
    clearItemRecord,
    getActivePaymentMethods,
    clearContactsSearch,
    getRelatedContacts,
    relatedContacts,
    checkoutClearCourseClassList,
    checkoutUpdateSummaryClassesDiscounts,
    paymentProcessStatus,
    onCheckoutClearPaymentStatus,
    updateSelectedClass,
    getClassPaymentPlans,
    hasErrors,
    summarryInvalid,
    summary,
    invalid,
    fundingInvoiceValues,
    fundingInvoiceInvalid,
    salesRelations,
    guided: launchGuided,
    hasEnrolmentPermission,
    enrolmentPermissionPending,
    paymentBusy
  } = props;

  const [useStandardCheckout, setUseStandardCheckout] = useState(false);
  const standardCheckoutSelected = useRef(false);
  const guided = launchGuided && !useStandardCheckout;
  const checkoutStore = useStore<State>();
  const [sidebarWidth, setSidebarWidth] = useState(SIDEBAR_DEFAULT_WIDTH);
  const [activeField, setActiveField] = useState<CheckoutPageType>(CheckoutPage.default);
  const [listContacts, setListContacts] = useState(contacts);
  const [selectedContact, setSelectedContact] = useState(undefined);
  const [openContactEditView, setOpenContactEditView] = useState(false);
  const [createNewContact, setCreateNewContact] = useState(false);
  const [selectedCourse, setSelectedCourse] = useState(undefined);
  const [openClassListView, setOpenClassListView] = useState(false);
  const [checkDirtyContactViewOnFocus, setCheckDirtyContactViewOnFocus] = useState(true);
  const [checkDirtyContactViewOnFocusCancel, setCheckDirtyContactViewOnFocusCancel] = useState(false);
  const [openedItem, setOpenedItem] = useState(undefined);
  const [openItemEditView, setOpenItemEditView] = useState(false);
  const [selectedDiscount, setSelectedDiscount] = useState(undefined);
  const [openDiscountView, setOpenDiscountView] = useState(false);
  const [customLoading, setCustomLoading] = useState(false);
  const [disablePayment, setDisablePayment] = useState(false);
  const [itemsSearch, setItemsSearch] = useState<string>(null);
  const [launchQuery] = useState(() => new URLSearchParams(window.location.search));
  const prefilledClassId = launchGuided ? parseCheckoutRecordId(launchQuery.get('courseClassId')) : undefined;
  const studentFirst = launchGuided && !prefilledClassId && launchQuery.has('studentId')
    && !['contactId', 'invoiceId', 'enrolmentId', 'leadId', 'waitingListIds', 'cartId', 'payment_intent'].some(key => launchQuery.get(key));
  const prefilledStudentId = studentFirst ? parseCheckoutRecordId(launchQuery.get('studentId')) : undefined;
  const [studentLookup, setStudentLookup] = useState<'loading' | 'ready' | 'unavailable' | 'denied'>('loading');
  const [guidedClassPending, setGuidedClassPending] = useState(Boolean(prefilledClassId));
  const [prefilledClassLoaded, setPrefilledClassLoaded] = useState(false);
  const [bookingSearch, setBookingSearch] = useState<{ query: string; rows: CheckoutContact[]; failed?: boolean }>();
  const bookingSearchRef = useRef<HTMLDivElement>(null);
  const guideFocusTimer = useRef<number>(undefined);

  useEffect(() => () => window.clearTimeout(guideFocusTimer.current), []);

  const hideAUSReporting = useAppSelector(state => state.location.countryCode !== 'AU');

  const mapedProducts = useMemo(() => products.map(checkoutProductMap), [products]);
  const mapedMbershipProducts = useMemo(() => membershipProducts.map(checkoutProductMap), [membershipProducts]);
  const mapedVouchers = useMemo(() => vouchers.map(checkoutVoucherMap), [vouchers]);

  const filterItems = item => item.name.trim().toLowerCase().includes(itemsSearch) || item.code.trim().toLowerCase().includes(itemsSearch);

  const filteredItems = useMemo(() => ({
    courses: itemsSearch ? courses.filter(filterItems) : courses,
    products: itemsSearch ? mapedProducts.filter(filterItems) : mapedProducts,
    vouchers: itemsSearch ? mapedVouchers.filter(filterItems) : mapedVouchers,
    membershipProducts: itemsSearch ? mapedMbershipProducts.filter(filterItems) : mapedMbershipProducts
  }), [
    itemsSearch,
    courses,
    mapedProducts,
    mapedVouchers,
    mapedMbershipProducts
  ]);

  const onCloseItemView = useCallback(() => {
    setOpenedItem(undefined);
    setOpenItemEditView(false);
    clearItemRecord();
    setActiveField(CheckoutPage.default);
  }, []);

  const clearDiscountView = useCallback(() => {
    setSelectedDiscount(undefined);
    setOpenDiscountView(false);
  }, []);

  const handleChangeStep = useCallback(
    (step: CheckoutCurrentStepType) => {
      const currentStep = getCheckoutCurrentStep(step);
      onChangeStep(step);
      if (currentStep > 0) {
        setActiveField(CheckoutPage.default);
        setOpenContactEditView(false);
        setSelectedContact(undefined);
        resetContactEditView();
        setOpenClassListView(false);
        setSelectedCourse(undefined);
        checkoutClearCourseClassList();
        onCloseItemView();
        clearDiscountView();
      }
    },
    [checkoutStep]
  );

  const onCloseClassList = useCallback(() => {
    setSelectedCourse(undefined);
    setOpenClassListView(false);
    checkoutClearCourseClassList();
    setActiveField(CheckoutPage.default);
  }, []);

  const getItemRecord = useCallback((item, type) => {
    switch (type) {
      case "membership":
        getMemberShipRecord(item);
        break;
      case "product":
        getProductRecord(item.id);
        break;
      case "voucher":
        getVoucherRecord(item);
        break;
      default:
        break;
    }
  }, []);

  const openItem = item => {
      if (checkoutStep > 0) handleChangeStep(CheckoutCurrentStep.shoppingCart);
      switch (item.type) {
        case "course":
          if (selectedCourse && selectedCourse.id === item.id) {
            return;
          }
          setSelectedCourse(item);
          setOpenClassListView(true);
          onCloseItemView();
          break;
        case "voucher":
        case "product":
        case "membership":
          if (openedItem && openedItem.id === item.id && openedItem.type === item.type) {
            return;
          }
          dispatch(initialize(CHECKOUT_ITEM_EDIT_VIEW_FORM, {
            items: ""
          }));
          getItemRecord(item, item.type);
          setOpenItemEditView(true);
          setOpenedItem(item);
          onCloseClassList();
          openSidebarDrawer();
          break;
        default:
          return;
      }
      setOpenContactEditView(false);
      setSelectedContact(undefined);
      resetContactEditView();
  };

  const openContactRow = (item, checkDirty = true) => {
      if (selectedContact && selectedContact.id === item.id) {
        return;
      }

      if ((isContactEditViewDirty || createNewContact) && checkDirty) {
        showConfirm({
          onConfirm: () => openContactRow(item, false),
          confirmMessage: createNewContact ? createConfirmMessage : "",
          ...(createNewContact ? { title: null } : {})
          });
        return;
      }

      setCreateNewContact(false);
      resetContactEditView();
      getContactRecord(item.id);
      setOpenContactEditView(true);
      setSelectedContact(item);
      setListContacts([]);
      onCloseClassList();
      onCloseItemView();
      openSidebarDrawer();
  };

  const onClearItemsSearch = useCallback((clearActive = false) => {
    if (clearActive) {
      setActiveField(CheckoutPage.default);
    }
  }, []);

  const onSelectHandler = (row, type, skipEditView?: boolean) => {
    setItemsSearch(null);

    switch (type) {
      case "contact":
        if (row.type === "create") {
          const parsedContact = parseContactSearch(guided && prefilledClassId ? value?.contacts || contactsSearch || '' : contactsSearch);
          const { firstName, lastName } = parsedContact;
          setCreateNewContact(true);
          setOpenContactEditView(true);
          setSelectedContact({ id: null, ...parsedContact });
          ContactInitial.firstName = firstName;
          ContactInitial.lastName = lastName;
          ContactInitial.student = { ...studentInitial };
          reset();
          setListContacts([]);
        } else {
          dispatch(change(form, "contacts", null));
          const check = selectedContacts.filter(c => c.id === row.id);
          if (check.length === 0) {
            row.relations = [];
            addSelectedContact(row);

            if (!skipEditView) {
              openContactRow(row);
            }
          }
        }
        onContactInit();
        break;
      case "course": {
        if (!skipEditView) {
          const course = checkoutCourseMap(row);
          course.id = uniqid();
          openItem(course);
          addSelectedItem(course);
        }
        dispatch(change(CHECKOUT_SELECTION_FORM_NAME, "items", ""));
        onClearItemsSearch(true);
        break;
      }
      case "voucher":
      case "product":
      case "membership":
        if (selectedItems.filter(i => i.id === row.id && i.type === type).length === 0) {
          processCheckoutSale(row, type);
          openItem(row);
          addSelectedItem(row);
        }
        dispatch(change(CHECKOUT_SELECTION_FORM_NAME, "items", ""));
        onClearItemsSearch(true);
        break;
    }
    if (type !== 'course') {
      setTimeout(() => {
        checkoutUpdateSummaryClassesDiscounts();
      }, 500);
    }
  };

  useEffect(() => {
    let current = true;
    dispatch(setCommonPlainSearch("Course", "currentlyOffered is true"));
    dispatch(setCommonPlainSearch("ArticleProduct", "isOnSale is true"));
    dispatch(setCommonPlainSearch("VoucherProduct", "isOnSale is true"));
    dispatch(setCommonPlainSearch("MembershipProduct", "isOnSale is true"));
    getCourses();
    getProducts();
    getVouchers();
    getMembershipProducts();
    getActivePaymentMethods();

    const query = launchQuery;
    const invoiceId = query.get("invoiceId");
    const enrolmentId = query.get("enrolmentId");
    const contactId = query.get("contactId");
    const leadId = query.get("leadId");
    const courseClassId = query.get("courseClassId");
    const waitingListIds = query.get("waitingListIds");
    const cartId = query.get("cartId");
    const transactionId = query.get("payment_intent");
    const onCourseSessionId = query.get("onCourseSessionId");

    const guidedSearch = launchGuided ? `?guided=1${prefilledClassId ? `&courseClassId=${prefilledClassId}`
      : studentFirst ? `&studentId=${prefilledStudentId ?? ''}` : ''}` : '';
    const hasOtherPrefill = invoiceId || enrolmentId || contactId || leadId || waitingListIds || cartId;
    if (prefilledClassId || studentFirst) dispatch(closeDrawer());
    if (!transactionId && (!prefilledClassId || hasOtherPrefill) && window.location.search && window.location.search !== guidedSearch) {
      history.replace(`/checkout${guidedSearch}`);
    }

    if (transactionId && onCourseSessionId) {
      processCheckoutStripePaymentRedirect(
        transactionId,
        onCourseSessionId,
        dispatch
      );
    }

    if (cartId) {
      processChekoutCartIds(
        cartId,
        onChangeStep,
        setActiveField,
        setCustomLoading,
        dispatch
      );
    }
    if (leadId) {
      processCheckoutLeadId(
        leadId,
        onChangeStep,
        setActiveField,
        setCustomLoading,
        dispatch
      );
    }
    if (waitingListIds) {
      processCheckoutWaitingListIds(
        waitingListIds.split(","),
        onChangeStep,
        setActiveField,
        setCustomLoading,
        dispatch
      );
    }
    if (courseClassId && (!launchGuided || prefilledClassId)) {
      const prefill = processCheckoutCourseClassId(courseClassId, {
        getItems: () => checkoutStore.getState().checkout.items,
        isCurrent: () => current,
        onCourseSelected: row => {
          if (!standardCheckoutSelected.current) onSelectHandler(row, 'course', true);
        },
        addSelectedItem,
        updateSelectedClass,
        getClassPaymentPlans,
        openItem: launchGuided ? undefined : openItem,
        dispatch
      });
      if (launchGuided) {
        prefill.finally(() => {
          if (current) setGuidedClassPending(false);
        });
      }
    }
    if (contactId) {
      processCheckoutContactId(contactId, onSelectHandler, dispatch);
    }
    if (invoiceId) {
      processCheckoutInvoiceId(
        invoiceId,
        onSelectHandler,
        onChangeStep,
        dispatch
      );
    }
    if (enrolmentId) {
      processCheckoutEnrolmentId(
        enrolmentId,
        onSelectHandler,
        dispatch
      );
    }
    return () => { current = false; };
  }, []);

  useEffect(() => {
    if (!prefilledStudentId || !hasEnrolmentPermission) return undefined;

    let active = true;
    CheckoutService.findBookingStudent(prefilledStudentId).then(student => {
      if (!active) return;
      if (student && !checkoutStore.getState().checkout.contacts.some(contact => contact.id === student.id)) {
        addSelectedContact({ ...student, relations: [] });
      }
      setStudentLookup(student ? 'ready' : 'unavailable');
    }).catch(error => {
      if (active) setStudentLookup(error?.status === 401 || error?.status === 403 ? 'denied' : 'unavailable');
    });

    return () => { active = false; };
  }, [addSelectedContact, checkoutStore, hasEnrolmentPermission, prefilledStudentId]);

  useEffect(() => {
    if (checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.shoppingCart) && contactsSearch && contactsSearch.length > 0) {
      setCheckDirtyContactViewOnFocus(true);
      contacts.splice(0, 0, {
        type: "create",
        name: "Create new student..."
      });
      setListContacts(contacts);
    }
  }, [contacts, contactsSearch]);

  useEffect(() => {
    if (contactEditRecord) {
      setListContacts(prev => {
        const updated = [...prev];
        const findIndex = updated.findIndex(c => c.id === contactEditRecord.id);

        if (findIndex !== -1) {
          latestActivityStorageHandler(
            { name: contactEditRecord.name, date: new Date().toISOString(), id: contactEditRecord.id },
            "Contacts"
          );

          updated[findIndex] = contactEditRecord;
        }
        return updated;
      });
    }
  }, [contactEditRecord]);

  useEffect(() => {
    if (selectedContacts.length > 0) {
      const ids = [];
      selectedContacts.forEach(sc => {
        if (sc.relations && sc.relations.length > 0) {
          sc.relations.forEach(r => {
            ids.push(r.relatedContactId);
          });
        }
      });
      if (ids.length > 0) {
        getRelatedContacts(`id in (${ids.join(",")})`);
      }
    }
  }, [selectedContacts]);

  const handleResizeCallback = useCallback(
    (...props) => {
      setSidebarWidth(props[2].getClientRects()[0].width);
    },
    []
  );

  const handleResizeStopCallback = useCallback(
    (...props) => {
      updateColumnsWidth(props[2].getClientRects()[0].width);
    },
    []
  );

  const onClearContactsSearch = useCallback(() => {
    clearContactsSearch();
    setListContacts([]);
  }, []);

  const handleFocusCallback = useCallback(
    (props, name) => {
      if (checkDirtyContactViewOnFocusCancel) {
        setCheckDirtyContactViewOnFocusCancel(false);
        setCheckDirtyContactViewOnFocus(true);
        props.target.blur();
        reset();
        return;
      }

      if ((isContactEditViewDirty || createNewContact) && checkDirtyContactViewOnFocus) {
        setCheckDirtyContactViewOnFocus(false);
        showConfirm(
          {
            onConfirm: () => {
              handleFocusCallback(props, name);
              onClearContactsSearch();
            },
            confirmMessage: createNewContact ? createConfirmMessage : "",
            onCancel: () => {
              setCheckDirtyContactViewOnFocusCancel(true);
            },
            ...(createNewContact ? { title: null } : {})
          }
        );
        return;
      }

      setActiveField(props.target.name);
      setOpenContactEditView(false);
      setSelectedContact(undefined);
      setCreateNewContact(false);
      resetContactEditView();
      setOpenClassListView(false);
      setSelectedCourse(undefined);
      checkoutClearCourseClassList();
      setOpenedItem(undefined);
      setOpenItemEditView(false);
      clearItemRecord();
      clearDiscountView();

      if (
        checkoutStep > 0
        && ![CheckoutPage.promocodes, CheckoutPage.fundingInvoiceCompanies].includes(name)
      ) {
        handleChangeStep(CheckoutCurrentStep.shoppingCart);
      }
    },
    [
      activeField,
      openContactEditView,
      selectedContact,
      checkoutStep,
      isContactEditViewDirty,
      createNewContact,
      checkDirtyContactViewOnFocus,
      checkDirtyContactViewOnFocusCancel
    ]
  );

  const onClose = useCallback(
    (props?: any, checkDirty = true) => {
      if ((isContactEditViewDirty || createNewContact) && checkDirty) {
        showConfirm({
          onConfirm: () => onClose(props, false)
        });
        return;
      }
      setActiveField(CheckoutPage.default);
      onClearContactsSearch();
      setOpenContactEditView(false);
      setCreateNewContact(false);
      setSelectedContact(undefined);
      resetContactEditView();
      reset();
    },
    [isContactEditViewDirty, createNewContact]
  );

  const onSelectDisabledHandler = useCallback(
    (row, type) => {
      switch (type) {
        case "contact":
          return selectedContacts.filter(c => c.id === row.id).length === 1;
        case "course":
          return false;
        case "product":
        case "voucher":
        case "membership":
          return selectedItems.filter(c => c.id === row.id && c.type === type).length === 1;
        default:
          return false;
      }
    },
    [selectedContacts, selectedItems]
  );

  const onContactDeleteHandler = useCallback(
    (e, i, row) => {
      removeContact(i);

      if (selectedContact && selectedContact.id === row.id) {
        setOpenContactEditView(false);
        setActiveField(CheckoutPage.default);
        setSelectedContact(undefined);
        resetContactEditView();
      }
    },
    [contactEditRecord, listContacts, selectedContact]
  );

  const onContactSave = useCallback(
    (value, dispatch, formProps) => {
      if (formProps.creatingNew) {
        setActiveField(CheckoutPage.default);
        setCreateNewContact(false);
        setOpenContactEditView(false);
        setSelectedContact(undefined);
      } else {
        setListContacts(prev => {
          const updated = [...prev];
          const findIndex = updated.findIndex(c => c.id === value.id);

          updated[findIndex] = value;
          return updated;
        });

        updateContact(value, value.id);
      }
    },
    [listContacts, selectedContacts]
  );

  const onSubmit = useCallback(() => { }, []);

  const onItemDeleteHandler = useCallback(
    (e, i, row) => {
      const onRemove = () => {
        removeItem(row.id, row.type);

        if (selectedCourse && selectedCourse.id === row.id) {
          onCloseClassList();
        }
        if (openedItem && openedItem.id === row.id && openedItem.type === row.type) {
          onCloseItemView();
        }
        if (row.cartAction && selectedItems.length) {
          const id = row.type === "course" ? row.courseId : row.id;
          row.id = id;

          dispatch(checkoutUpdateRelatedItems(
            [],
            [...salesRelations,
                {
                  cartAction: row.cartAction,
                  toItem: {
                    id,
                    cartItem: row,
                    type: row.type.capitalize(),
                    link: `/${row.type.toLowerCase()}/${id}`
                  },
                  fromItem: { id: selectedItems[0].id }
                }
              ]
          ));
        }

        const addedRelations = selectedItems.filter(s => s.fromItemRelation
          && (s.fromItemRelation.id === row.id || s.fromItemRelation.id === row.courseId)
          && s.fromItemRelation.type === row.type);

        if (addedRelations.length) {
          addedRelations.forEach(rel => {
            removeItem(rel.id, rel.type);
          });
        }

        setTimeout(() => {
          checkoutUpdateSummaryClassesDiscounts();
        }, 500);
      };

      if (row.cartAction === "Add but do not allow removal") {
        showConfirm({
          onConfirm: onRemove,
          confirmMessage: "The item you are removing is required by another item in the shopping cart.",
        });
      } else {
        onRemove();
      }
    },
    [selectedCourse, salesRelations, selectedItems, openedItem]
  );

  const debouncedSearchUpdate = useCallback<any>(debounce((name, val) => setItemsSearch(val.trim().toLowerCase()), 800), []);

  const onClearItemsSearchField = () => {
    setItemsSearch(null);
  };

  const noItemMsg = useMemo(() => {
    if (
      value
      && value.items
      && !filteredItems.courses.length
      && !filteredItems.products.length
      && !filteredItems.vouchers.length
      && !filteredItems.membershipProducts.length
    ) {
      return `No Items found for "${value.items}"`;
    }
    return null;
  }, [
    value,
    filteredItems
  ]);

  const noContactMsg = useMemo(() => {
    if (value && value.contacts && !contacts.length && !contactsLoading) {
      return `No contacts found for "${value.contacts}"`;
    }
    return null;
  }, [value, contacts, contactsLoading]);

  const handleSummmayClick = () => {
    handleChangeStep(CheckoutCurrentStep.summary);
    setActiveField(CheckoutPage.summary);
    dispatch({ type: FETCH_FINISH });
  };

  const handlePaymentClick = () => {
    handleChangeStep(CheckoutCurrentStep.payment);
    onCheckoutClearPaymentStatus();
    dispatch({ type: FETCH_FINISH });
  };

  const handleShoppingCartExpand = () => {
    handleChangeStep(CheckoutCurrentStep.shoppingCart);
    setActiveField(CheckoutPage.default);
    dispatch({ type: FETCH_FINISH });
  };

  const openDiscount = useCallback(
    row => {
      if (selectedDiscount && selectedDiscount.id === row.id && selectedDiscount.type === row.type) {
        return;
      }
      setSelectedDiscount(row);
      setOpenDiscountView(true);
      setActiveField(CheckoutPage.promocodes);
    },
    [selectedDiscount]
  );

  const onClassSelect = (selectedClass: CheckoutCourseClass) => {
    const updatedCourse: CheckoutCourse = {
      ...selectedCourse,
      price: selectedClass.price,
      animate: true,
      discount: null,
      discounts: [],
      discountExTax: 0,
      studyReason: "Not stated",
      class: { ...selectedClass }
    };

    if (selectedItems.some(i => i.id === updatedCourse.id)) {
      updateSelectedClass(updatedCourse);
    } else {
      addSelectedItem(updatedCourse);
    }

    if (guided) {
      onCloseClassList();
    } else {
      setSelectedCourse(updatedCourse);
      openSidebarDrawer();
    }
    getClassPaymentPlans(updatedCourse);
    setTimeout(() => {
      checkoutUpdateSummaryClassesDiscounts();
    }, 500);
  };

  const handleFundingInvoiceClick = () => {
    handleChangeStep(CheckoutCurrentStep.fundingInvoice);
    setActiveField(CheckoutPage.fundingInvoiceSummary);
    dispatch(change(CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM,
      "fundingInvoices",
      fundingInvoiceValues.fundingInvoices.map((f, ind) => ({
        ...f,
        active: ind === 0
      }))));
  };
  
  const bookableItems = selectedItems.filter(item => item.type !== "course" || item.class);
  const hasItem = bookableItems.length > 0;
  const hasContact = selectedContacts.length > 0;
  const isSummaryAvailable = hasContact && (hasItem || Boolean(summary.previousOwing.invoices.length));
  const selectedFundingClasses = selectedItems.filter(item => item.type === 'course' && item.checked);
  const fundingClassId = selectedFundingClasses[0]?.class?.id;
  const fundingContactId = selectedContacts[0]?.id;
  const fundingInvoices = fundingInvoiceValues?.fundingInvoices;
  // Calculated funding rows can arrive after the user changes the booking.
  const currentFundingInvoices = Boolean(fundingContactId && fundingClassId && fundingInvoices?.length)
    && fundingInvoices.every(invoice => {
      const enrolment = invoice.item?.enrolment;
      return enrolment?.contact?.id === fundingContactId && enrolment.items?.length
        && enrolment.items.every(item => item.class?.id === fundingClassId);
    });
  const showFundingInvoices = !hideAUSReporting && isSummaryAvailable && selectedContacts.length === 1
    && selectedFundingClasses.length === 1 && Boolean(fundingInvoices?.length) && (!guided || currentFundingInvoices);
  
  const isCreateLeadAvailable = useMemo(() => selectedContacts.length === 1
    && selectedItems.length > 0
    && !summary.previousOwing.invoices.length
    && !selectedItems.some(i => i.type !== "course" || i.class),
    [selectedItems, selectedContacts, summary.previousOwing.invoices.length]);

  const paymentComplete = paymentProcessStatus === "success";
  const paymentStepDisabled = paymentComplete || hasErrors || summarryInvalid || fundingInvoiceInvalid
    || (!summary.list.some(l => l.items.some(li => li.checked))
      && !summary.voucherItems.some(i => i.checked)
      && !summary.previousOwing.invoices.length);
  const studentStatus = !prefilledStudentId ? 'unavailable'
    : enrolmentPermissionPending ? 'loading' : !hasEnrolmentPermission ? 'denied' : studentLookup;
  const guidedStudentPending = guided && studentFirst && studentStatus !== 'ready';
  const studentHref = pilotStudentRecordLink(prefilledStudentId);
  const prefilledStudent = guided && prefilledStudentId && selectedContacts.find(contact => contact.id === prefilledStudentId);
  const guideNavigationDisabled = !hasEnrolmentPermission || paymentBusy || paymentComplete
    || isContactEditViewDirty || createNewContact || guidedClassPending || guidedStudentPending;
  const isBookingStep = checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.shoppingCart);
  const isFundingStep = checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.fundingInvoice);
  const isPaymentStep = checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.payment);
  const prefilledItem = prefilledClassId && bookableItems.find(item => item.class?.id === prefilledClassId);
  const prefilledClass = prefilledItem?.class;
  const showPrefilledBooking = Boolean(guided && prefilledClassId && (prefilledClass || !prefilledClassLoaded) && isBookingStep
    && (activeField === CheckoutPage.default || activeField === CheckoutPage.contacts)
    && !openContactEditView && !selectedContact && !openItemEditView && !openedItem && !openClassListView && !selectedCourse);
  const isPeopleStage = activeField === CheckoutPage.contacts || openContactEditView
    || (activeField !== CheckoutPage.items && !openClassListView && (studentFirst ? !hasContact : hasItem || isSummaryAvailable));
  const guideStage: GuidedCheckoutStage = isBookingStep ? isPeopleStage ? 'people' : 'class'
    : isFundingStep ? 'funding' : isPaymentStep ? 'payment' : 'review';
  const guideNeedsFundingReview = guideStage === 'review' && showFundingInvoices;
  const guideContinue = isBookingStep ? handleSummmayClick
    : guideNeedsFundingReview ? handleFundingInvoiceClick : handlePaymentClick;
  const guideBack = isFundingStep ? handleSummmayClick : handleShoppingCartExpand;
  const payer = guided ? summary.list.find(item => item.payer)?.contact : null;

  const confirmExitBooking = (event: React.MouseEvent<HTMLAnchorElement>, destination: string) => {
    if (event.metaKey || event.ctrlKey || event.altKey || event.shiftKey) return;
    if (paymentBusy) {
      event.preventDefault();
      return;
    }

    const hasBookingWork = selectedContacts.some(contact => contact.id !== prefilledStudentId)
      || createNewContact || isContactEditViewDirty || openItemEditView
      || bookableItems.some(item => !prefilledClassId || item.class?.id !== prefilledClassId);
    if (!paymentComplete && hasBookingWork) {
      event.preventDefault();
      showConfirm({
        title: $t('guided_checkout_leave_booking'),
        confirmMessage: $t('guided_checkout_leave_booking_message'),
        confirmButtonText: $t('guided_checkout_leave_booking'),
        cancelButtonText: $t('guided_checkout_keep_booking'),
        onConfirm: () => history.push(destination)
      });
    }
  };

  const switchToStandardCheckout = () => {
    standardCheckoutSelected.current = true;
    setUseStandardCheckout(true);
    if (prefilledItem) openItem(prefilledItem);
    else setActiveField(CheckoutPage.default);
    openSidebarDrawer();
  };

  const bookingQuery = showPrefilledBooking && prefilledClass ? (value?.contacts || '').replace(/["\\]/g, ' ').trim().slice(0, 120) : '';
  const currentBookingSearch = bookingQuery && bookingSearch?.query === bookingQuery ? bookingSearch : null;

  useEffect(() => {
    if (prefilledClass) setPrefilledClassLoaded(true);
  }, [prefilledClass]);

  useEffect(() => {
    setBookingSearch(undefined);
    if (!bookingQuery) return;

    let active = true;
    const timer = window.setTimeout(() => {
      CheckoutService.findBookingContacts(bookingQuery)
        .then(rows => {
          if (active) setBookingSearch({ query: bookingQuery, rows });
        })
        .catch(() => {
          if (active) setBookingSearch({ query: bookingQuery, rows: [], failed: true });
        });
    }, 350);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [bookingQuery]);

  const focusGuidedSearch = (field: "contacts" | "items") => {
    if (guideNavigationDisabled) return;

    openSidebarDrawer();
    window.clearTimeout(guideFocusTimer.current);
    const focusVisibleInput = () => {
      const inputs = document.querySelectorAll<HTMLInputElement>(`form[data-guided-checkout] input[name="${field}"]`);
      const input = [...inputs].find(element => element.getClientRects().length > 0 && !element.disabled);
      if (input) input.focus();
      return Boolean(input);
    };

    if (!focusVisibleInput()) {
      guideFocusTimer.current = window.setTimeout(focusVisibleInput, 250);
    }
  };

  const renderContactSearch = (inline = false) => (
    <CheckoutContactSearch
      form={form}
      dispatch={dispatch}
      value={value}
      setActiveField={setActiveField}
      handleFocusCallback={handleFocusCallback}
      onClearContactsSearch={onClearContactsSearch}
      onContactDeleteHandler={onContactDeleteHandler}
      selectedContacts={selectedContacts}
      selectedItems={selectedItems}
      selectedContact={selectedContact}
      openContactRow={openContactRow}
      summary={summary}
      guided={guided}
      inline={inline}
    />
  );

  const addBookingContact = (row, type) => {
    const useInBooking = guided && row.type !== 'create';
    onSelectHandler(row, type, useInBooking);
    if (useInBooking) {
      setActiveField(CheckoutPage.default);
      if (bookingSearchRef.current && window.matchMedia('(pointer: fine)').matches) {
        bookingSearchRef.current.querySelector('input')?.focus({ preventScroll: true });
      }
    }
  };
  
  const createLeadButton = useMemo(() => (
    <div className="centeredFlex justify-content-center mt-3 mb-3">
      <Button
        variant="outlined"
        color="primary"
        size="large"
        href={selectedContacts[0]
          ? `/lead/new?courseIds=${selectedItems.map(s => s.courseId)}&contactId=${selectedContacts[0]?.id}&contactName=${getContactFullName(selectedContacts[0] as any)}`
          : ""}
        target="_blank"
      >
        {$t('create_lead')}
      </Button>
    </div>
    ),
  [selectedItems, selectedContacts]);

  const checkoutContent = (
    <div className={clsx("root", classes.root)}>
      <ResizableWrapper
        maxWidth="60%"
        onResizeStop={handleResizeStopCallback}
        onResize={handleResizeCallback}
        sidebarWidth={sidebarWidth || SIDEBAR_DEFAULT_WIDTH}
        className={clsx(classes.sideBar, showPrefilledBooking && 'd-none')}
        classes={{
          sideBarWrapper: classes.sideBarWrapper
        }}
      >
        <Drawer classes={{ drawerPaper: classes.drawerPaper }}>
          <form onSubmit={handleSubmit(onSubmit)} autoComplete="off" data-guided-checkout={guided ? "true" : undefined}>
            <div className="pl-2 pr-2 pt-3">
              <CheckoutSectionExpandableRenderer
                title={$t('shopping_cart')}
                expanded={checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.shoppingCart)}
                onExpanded={handleShoppingCartExpand}
                disabled={paymentProcessStatus === "success" || summarryInvalid}
              >
                {!showPrefilledBooking && renderContactSearch()}

                <HeaderField
                  heading="Items"
                  name={CheckoutPage.items}
                  placeholder={$t('find_course_or_item')}
                  onFocus={handleFocusCallback}
                  SelectedItemView={(
                    <SelectedItemRenderer
                      selectedCourse={selectedCourse}
                      openedItem={openedItem}
                      selectedContacts={selectedContacts}
                      items={selectedItems}
                      openRow={openItem}
                      onDelete={onItemDeleteHandler}
                    />
                  )}
                  form={form}
                  dispatch={dispatch}
                  onSearch={debouncedSearchUpdate}
                  onClearSearch={onClearItemsSearchField}
                  value={value}
                />
                {guided && (value?.contacts || value?.items) && (
                  <Button type="button" variant="contained" color="secondary" size="small"
                    sx={{ display: { xs: 'inline-flex', md: 'none' }, m: 1 }} onClick={() => dispatch(closeDrawer())}>
                    {$t('guided_checkout_show_results')}
                  </Button>
                )}
              </CheckoutSectionExpandableRenderer>

              {isCreateLeadAvailable && createLeadButton}

              {isSummaryAvailable
                && (
                <>
                  <CheckoutSectionExpandableRenderer
                    title={$t('summary')}
                    expanded={checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.summary)}
                    onExpanded={handleSummmayClick}
                    disabled={paymentProcessStatus === "success"}
                  >
                    <CheckoutPromoCodesHeaderField
                      setActiveField={setActiveField}
                      handleFocusCallback={handleFocusCallback}
                      openDiscountRow={openDiscount}
                      selectedDiscount={selectedDiscount}
                      clearDiscountView={clearDiscountView}
                      dispatch={dispatch}
                      disabled={summarryInvalid}
                    />

                    <CheckoutSummaryHeaderField
                      activeField={activeField}
                      setActiveField={setActiveField}
                      selectedContacts={selectedContacts}
                      clearDiscountView={clearDiscountView}
                    />
                  </CheckoutSectionExpandableRenderer>

                  {showFundingInvoices && (
                    <CheckoutSectionExpandableRenderer
                      title={$t('funding_invoices')}
                      expanded={checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.fundingInvoice)}
                      onExpanded={handleFundingInvoiceClick}
                      disabled={paymentProcessStatus === "success"}
                    >
                      <CheckoutFundingThisInvoice dispatch={dispatch} />
                    </CheckoutSectionExpandableRenderer>
                 )}

                  <CheckoutSectionExpandableRenderer
                    title={$t('Payment')}
                    expanded={checkoutStep === getCheckoutCurrentStep(CheckoutCurrentStep.payment)}
                    onExpanded={handlePaymentClick}
                    disabled={paymentStepDisabled}
                  >
                    <CheckoutPaymentHeaderField
                      form={form}
                      dispatch={dispatch}
                      activeField={activeField}
                      setActiveField={setActiveField}
                      selectedDiscount={selectedDiscount}
                      setSelectedDiscount={setSelectedDiscount}
                      setDisablePayment={setDisablePayment}
                      formInvalid={invalid}
                    />
                  </CheckoutSectionExpandableRenderer>
                </>
                )}
            </div>
          </form>
        </Drawer>
      </ResizableWrapper>

      <div className={guided ? classes.guidedPanel : undefined}
        style={guided ? undefined : { width: `calc(100% - ${sidebarWidth}px)` }}>
        <div className={clsx({ "d-none": checkoutStep !== getCheckoutCurrentStep(CheckoutCurrentStep.shoppingCart) })}>
          <div className="appFrame flex-fill root">
            <LoadingIndicator
              customLoading={customLoading}
            />
            { !openItemEditView
              && !openedItem
              && !openClassListView
              && !selectedCourse
              && !openContactEditView
              && !selectedContact && (
                <>
                  <AppBarContainer
                    hideHelpMenu
                    hideSubmitButton
                    disableInteraction
                    sidebarWidth={sidebarWidth}
                    actions={guided && prefilledClass && activeField === CheckoutPage.items ? (
                      <Button type="button" color="inherit" onClick={() => {
                        setActiveField(CheckoutPage.default);
                        dispatch(closeDrawer());
                      }}>
                        {$t('guided_checkout_back_to_booking')}
                      </Button>
                    ) : undefined}
                    title={(
                      <CheckoutAppBar
                        title={
                          showPrefilledBooking ? $t('guided_checkout_booking')
                            : activeField === CheckoutPage.contacts && noContactMsg !== null
                            ? noContactMsg
                            : activeField === CheckoutPage.items && noItemMsg !== null
                              ? noItemMsg
                              : guided && activeField === CheckoutPage.default
                                ? $t(isPeopleStage ? 'guided_checkout_people_step' : 'guided_checkout_class_step')
                                : titles[activeField]
                        }
                      />
                    )}
                  >
                    <div className="w-100">
                      {showPrefilledBooking && (
                        <PrefilledClassBooking
                          classWorkspace={classWorkspacePath(prefilledClassId)}
                          classRecord={prefilledClass || undefined}
                          contacts={selectedContacts}
                          otherItems={bookableItems.filter(item => item.class?.id !== prefilledClassId).map(item => item.class?.name || item.name)}
                          readOnlyContactId={summary.vouchers.find(voucher => voucher.redeemableById)?.redeemableById}
                          loading={guidedClassPending && !prefilledClass}
                          search={<div ref={bookingSearchRef} className={classes.prefilledSearch}>{renderContactSearch(true)}</div>}
                          results={(
                            <>
                              {bookingQuery && !currentBookingSearch && <Typography role="status" sx={{ mt: 1.5 }}>{$t('loading')}</Typography>}
                              {currentBookingSearch?.failed && (
                                <Typography role="alert" sx={{ mt: 1.5 }}>{$t('guided_checkout_search_learners_failed')}</Typography>
                              )}
                              {currentBookingSearch && !currentBookingSearch.failed && currentBookingSearch.rows.length === 0 && (
                                <Typography role="status" sx={{ mt: 1.5 }}>{$t('guided_checkout_no_learners')}</Typography>
                              )}
                              <EnrolContactListView
                                title={$t('guided_checkout_context_contact')}
                                contacts={currentBookingSearch && !currentBookingSearch.failed
                                  ? [...currentBookingSearch.rows, { type: 'create', name: $t('guided_checkout_create_learner') }] : []}
                                relatedContacts={hasContact ? relatedContacts : []}
                                onChangeHandler={addBookingContact}
                                disabledHandler={onSelectDisabledHandler}
                                searchString={bookingQuery}
                                selectedContacts={selectedContacts}
                                contactsLoading={false}
                              />
                            </>
                          )}
                          canReview={!guideNavigationDisabled && isSummaryAvailable}
                          canEditCart={!guideNavigationDisabled}
                          onEditContact={openContactRow}
                          onRemoveContact={(contact, index) => onContactDeleteHandler(null, index, contact)}
                          onEditCart={() => {
                            setActiveField(CheckoutPage.items);
                            focusGuidedSearch('items');
                          }}
                          onReview={handleSummmayClick}
                          onUseStandardCheckout={switchToStandardCheckout}
                        />
                      )}
                      {guided && studentFirst && (
                        <GuidedStudentBookingNotice studentHref={studentHref} status={studentStatus}
                          onBack={event => confirmExitBooking(event, studentHref)} />
                      )}
                      {guided && !showPrefilledBooking && (
                        <GuidedBookingContext
                          items={bookableItems.map(item => item.class?.name || item.name)}
                          contacts={selectedContacts.map(contact => getContactFullName(contact as any))}
                          payer={getContactFullName(payer as any)}
                        />
                      )}
                      {guided && !guidedStudentPending && !showPrefilledBooking && activeField === CheckoutPage.default && (
                        <GuidedBookingPrompt
                          hasContact={hasContact}
                          hasItem={hasItem}
                          hasClass={bookableItems.some(item => item.type === "course")}
                          loading={guidedClassPending}
                          readyToReview={isSummaryAvailable}
                          disabled={guideNavigationDisabled}
                          studentFirst={Boolean(prefilledStudent)}
                          onFindContact={() => focusGuidedSearch("contacts")}
                          onFindClass={() => focusGuidedSearch("items")}
                        />
                      )}
                      {!showPrefilledBooking && !openContactEditView && activeField === CheckoutPage.contacts && (
                        <div>
                          <EnrolContactListView
                            title={`${listContacts.length > 1 ? "Contacts" : "Contact"}`}
                            contacts={listContacts}
                            relatedContacts={relatedContacts}
                            onChangeHandler={addBookingContact}
                            disabledHandler={onSelectDisabledHandler}
                            searchString={value && value.contacts}
                            selectedContacts={selectedContacts}
                            contactsLoading={contactsLoading}
                          />
                        </div>
                      )}

                      {!openItemEditView && !openClassListView && activeField === CheckoutPage.items && (
                        <div>
                          <EnrolItemListView
                            courses={filteredItems.courses}
                            products={filteredItems.products}
                            vouchers={filteredItems.vouchers}
                            membershipProducts={filteredItems.membershipProducts}
                            onChangeHandler={onSelectHandler}
                            disabledHandler={onSelectDisabledHandler}
                            searchString={itemsSearch}
                            selectedItems={selectedItems}
                            salesRelations={salesRelations}
                          />
                        </div>
                      )}
                    </div>
                  </AppBarContainer>
                </>
              )}

            {openContactEditView && (contactEditRecord || createNewContact) && (
              <CheckoutContactEditView
                creatingNew={createNewContact}
                showConfirm={showConfirm}
                onSave={onContactSave}
                onClose={onClose}
                sidebarWidth={sidebarWidth}
              />
            )}

            {openClassListView  && (
              <EnrolCourseClassView
                course={selectedCourse}
                onClose={onCloseClassList}
                onClassSelect={onClassSelect}
                selectedItems={selectedItems}
              />
            )}

            {openItemEditView && itemEditRecord && (
              <CheckoutItemView openedItem={openedItem} onClose={onCloseItemView} summary={summary} />
            )}
          </div>
        </div>
        <div className={clsx("root", { "d-none": checkoutStep !== getCheckoutCurrentStep(CheckoutCurrentStep.summary) })}>
          <CheckoutSummaryComp
            checkoutStep={checkoutStep}
            onChangeStep={onChangeStep}
            activeField={activeField}
            openDiscountView={openDiscountView}
            selectedDiscount={selectedDiscount}
            selectedContacts={selectedContacts}
            summaryList={summary.list}
          />
        </div>
        <div className={clsx("root", { "d-none": checkoutStep !== getCheckoutCurrentStep(CheckoutCurrentStep.fundingInvoice) })}>
          <CheckoutFundingInvoiceForm
            activeField={activeField}
            guided={guided}
            titles={titles}
          />
        </div>
        <div className={clsx("root", { "d-none": checkoutStep !== getCheckoutCurrentStep(CheckoutCurrentStep.payment) })}>
          <CheckoutPaymentPage
            activeField={activeField}
            titles={titles}
            selectedDiscount={selectedDiscount}
            disablePayment={disablePayment}
            guidedStudentLaunch={guided && studentFirst}
            guidedStudentId={prefilledStudent ? prefilledStudent.id : undefined}
          />
        </div>
      </div>
    </div>

  );

  if (!launchGuided) return checkoutContent;

  return (
    <GuidedCheckoutLayout workspaceClass={classes.guidedWorkspace} bodyClass={classes.guidedBody} header={guided && (
      <GuidedCheckoutHeader
        stage={guideStage}
        fundingAvailable={showFundingInvoices}
        hasItem={hasItem}
        hasContact={hasContact}
        onHome={event => confirmExitBooking(event, PILOT_HOME_PATH)}
        homeDisabled={paymentBusy}
        studentFirst={studentFirst}
        noPaymentRequired={Boolean(prefilledStudent && !isFundingStep && !paymentStepDisabled
          && !fundingInvoiceValues?.fundingInvoices?.length && isFreeStudentBooking(prefilledStudent.id, summary))}
        onBack={isBookingStep || paymentComplete || (summarryInvalid && !isFundingStep) ? undefined : guideBack}
        onContinue={isPaymentStep || showPrefilledBooking ? undefined : guideContinue}
        navigationDisabled={guideNavigationDisabled}
        continueDisabled={!isSummaryAvailable || (!isBookingStep && !guideNeedsFundingReview && paymentStepDisabled)}
      />
    )}>
      {checkoutContent}
    </GuidedCheckoutLayout>
  );
});

const mapStateToProps = (state: State) => ({
  value: getFormValues(CHECKOUT_SELECTION_FORM_NAME)(state),
  isContactEditViewDirty: isDirty(CHECKOUT_CONTACT_EDIT_VIEW_FORM_NAME)(state),
  contactEditRecord: state.checkout.contactEditRecord,
  itemEditRecord: state.checkout.itemEditRecord,
  salesRelations: state.checkout.salesRelations,
  contacts: state.plainSearchRecords["Contact"].items,
  contactsSearch: state.plainSearchRecords["Contact"].search,
  contactsLoading: state.plainSearchRecords["Contact"].loading,
  courses: state.plainSearchRecords["Course"].items,
  coursesSearch: state.plainSearchRecords["Course"].search,
  contactsRowsCount: state.plainSearchRecords["Contact"].rowsCount,
  products: state.plainSearchRecords["ArticleProduct"].items,
  vouchers: state.plainSearchRecords["VoucherProduct"].items,
  membershipProducts: state.plainSearchRecords["MembershipProduct"].items,
  selectedContacts: state.checkout.contacts,
  selectedItems: state.checkout.items,
  relatedContacts: state.checkout.relatedContacts,
  paymentProcessStatus: state.checkout.payment.process.status,
  paymentBusy: Boolean(state.checkout.payment.isProcessing || state.checkout.payment.isFetchingDetails),
  hasEnrolmentPermission: state.access.ENROLMENT_CREATE === true,
  enrolmentPermissionPending: typeof state.access.ENROLMENT_CREATE !== 'boolean',
  summary: state.checkout.summary,
  hasErrors: state.checkout.hasErrors,
  summarryInvalid: isInvalid(SUMMARRY_FORM)(state),
  fundingInvoiceInvalid: isInvalid(CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM)(state),
  fundingInvoiceValues: getFormValues(CHECKOUT_FUNDING_INVOICE_SUMMARY_LIST_FORM)(state)
});

const mapDispatchToProps = (dispatch: Dispatch<any>) => ({
  openSidebarDrawer: () => dispatch(openDrawer()),
  updateColumnsWidth: (preferenceLeftColumnWidth: number) => {
    dispatch(updateColumnsWidth({ preferenceLeftColumnWidth }));
  },
  getContactTags: () => dispatch(getContactTags()),
  onContactInit: () => {
    dispatch(setListEditRecord(ContactInitial));
    dispatch(initialize(CHECKOUT_CONTACT_EDIT_VIEW_FORM_NAME, ContactInitial));
  },
  resetContactEditView: () => {
    dispatch(initialize(CHECKOUT_CONTACT_EDIT_VIEW_FORM_NAME, null));
    dispatch(setListEditRecord(null));
    dispatch(checkoutClearContactEditRecord());
  },
  clearContactsSearch: () => dispatch(clearCommonPlainRecords("Contact")),
  getContactRecord: (id: number) => dispatch(checkoutGetContact(id)),
  getCountries: () => dispatch(getCountries()),
  getLanguages: () => dispatch(getLanguages()),
  getContactsRelationTypes: () => dispatch(getContactsRelationTypes()),
  getContactsConcessionTypes: () => dispatch(getContactsConcessionTypes()),
  getTaxTypes: () => dispatch(getContactsTaxTypes()),
  showConfirm: props =>
    dispatch(showConfirm(props)),
  getCourses: (offset?: number) => dispatch(
    getCommonPlainRecords("Course", offset, "code,name,isTraineeship", true, null, PLAIN_LIST_MAX_PAGE_SIZE)
  ),
  getProducts: (offset?: number) =>
    dispatch(getCommonPlainRecords("ArticleProduct", offset, CHECKOUT_PRODUCT_COLUMNS, true, null, PLAIN_LIST_MAX_PAGE_SIZE)),
  getVouchers: (offset?: number) =>
    dispatch(getCommonPlainRecords("VoucherProduct", offset, CHECKOUT_VOUCHER_COLUMNS, true, null, PLAIN_LIST_MAX_PAGE_SIZE)),
  getMembershipProducts: (offset?: number) => dispatch(
    getCommonPlainRecords("MembershipProduct", offset, CHECKOUT_MEMBERSHIP_COLUMNS, true, null, PLAIN_LIST_MAX_PAGE_SIZE)
  ),
  addSelectedContact: contact => dispatch(addContact(contact)),
  removeContact: index => dispatch(removeContact(index)),
  updateContact: (contact, id) => dispatch(updateContact(contact, id)),
  addSelectedItem: (item: any) => dispatch(addItem(item)),
  removeItem: (itemId: number, itemType: string) => dispatch(removeItem(itemId, itemType)),
  checkoutClearCourseClassList: () => dispatch(checkoutClearCourseClassList()),
  getMemberShipRecord: (item: any) => dispatch(checkoutGetMembership(item.id)),
  getProductRecord: (id: number) => dispatch(checkoutGetProduct(id)),
  getVoucherRecord: (item: any) => dispatch(checkoutGetVoucher(item)),
  clearItemRecord: () => {
    dispatch(initialize(CHECKOUT_ITEM_EDIT_VIEW_FORM, null));
    dispatch(clearCheckoutItemRecord());
  },
  getActivePaymentMethods: () => dispatch(checkoutGetActivePaymentMethods()),
  onCheckoutClearPaymentStatus: () => dispatch(checkoutClearPaymentStatus()),
  getRelatedContacts: (search: string) => dispatch(getRelatedContacts(search, CHECKOUT_CONTACT_COLUMNS, true, "lastName,firstName")),
  checkoutUpdateSummaryClassesDiscounts: () => dispatch(checkoutUpdateSummaryClassesDiscounts()),
  updateSelectedClass: item => dispatch(updateClassItem(item)),
  getClassPaymentPlans: item => dispatch(checkoutGetClassPaymentPlans(item))
});

export default reduxForm<any, Props>({
  form: CHECKOUT_SELECTION_FORM_NAME
})(connect<any, any, any>(mapStateToProps, mapDispatchToProps)(withStyles(CheckoutSelectionForm, styles)));

/*
 * Copyright ish group pty ltd 2022.
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License version 3 as published by the Free Software Foundation.
 *
 *  This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.
 */

import { Course, CourseClass, Currency, Discount, InvoiceType, Tax } from '@api/model';
import Lock from '@mui/icons-material/Lock';
import LockOpen from '@mui/icons-material/LockOpen';
import { Grid, Typography } from '@mui/material';
import IconButton from '@mui/material/IconButton';
import $t from '@t';
import { Decimal } from 'decimal.js-light';
import {
  decimalMul,
  EditInPlaceMoneyField,
  LinkAdornment,
  stubFunction
} from 'ish-ui';
import { normalizeNumberToPositive } from 'ish-ui/dist/utils/numbers/numbersNormalizing';
import React, { useEffect, useMemo, useRef, useState } from 'react';
import { connect } from 'react-redux';
import { Dispatch } from 'redux';
import { change } from 'redux-form';
import { IAction } from '../../../../common/actions/IshAction';
import InstantFetchErrorHandler from '../../../../common/api/fetch-errors-handlers/InstantFetchErrorHandler';
import FormField from '../../../../common/components/form/formFields/FormField';
import Uneditable from '../../../../common/components/form/formFields/Uneditable';
import LoadingIndicator from '../../../../common/components/progress/LoadingIndicator';
import EntityService from '../../../../common/services/EntityService';
import { getCustomColumnsMap } from '../../../../common/utils/common';
import {
  bankRounding,
  getCurrentTax,
  getPriceAndDeductionsByTotal,
  getTotalAndDeductionsByPrice,
  useAppSelector
} from '../../../../common/utils/hooks';
import { AccountTypes } from '../../../../model/entities/Account';
import { InvoiceLineWithTotal } from '../../../../model/entities/Invoice';
import { State } from '../../../../reducers/state';
import { accountLabelCondition } from '../../accounts/utils';
import CourseItemRenderer from '../../courses/components/CourseItemRenderer';
import { courseFilterCondition, openCourseLink } from '../../courses/utils';
import { openDiscountsLink, plainDiscountToAPIModel } from '../../discounts/utils';
import { INVOICE_LINE_DISCOUNT_AQL, INVOICE_LINE_DISCOUNT_COLUMNS } from '../constants';
import { InvoicesState } from '../reducers/state';
import {
  getFeeOverrideLineAmounts,
  getInvoiceLineDiscount,
  getInvoiceLineDiscountRecalculation,
  getInvoiceLineTaxChangeRecalculation,
  getInvoiceLineTotalEach,
  sortCourseClassesByCode
} from '../utils';

interface HeaderProps {
  row: InvoiceLineWithTotal;
  shortCurrencySymbol: string;
}

export const HeaderContent = React.memo<HeaderProps>(({ row, shortCurrencySymbol }) => {
  return (
    <div className="w-100 d-grid gridTemplateColumns-1fr">
      <div>
        <Typography variant="subtitle2" noWrap>
          {row.title}
        </Typography>
      </div>

      <Typography variant="body2" color="textSecondary" className="centeredFlex pl-1">
        <EditInPlaceMoneyField
          inline
          currencySymbol={shortCurrencySymbol}
          input={{ value: row.total, onChange: stubFunction, onBlur: stubFunction } as any}
          meta={{} as any}
          disabled
        />
      </Typography>
    </div>
  );
});

const USE_ALL_ACCOUNTS_FLAG = "allAccounts";

interface InvoiceLineBaseProps {
  row: InvoiceLineWithTotal,
  rows: InvoiceLineWithTotal[];
  item: string;
  isNew: boolean;
  currency: Currency;
  twoColumn: boolean;
  dispatch: Dispatch<IAction>;
  form: string;
  taxes: Tax[];
  accountTypes: AccountTypes;
  selectedContact: InvoicesState['selectedContact'];
  type: InvoiceType;
}

const InvoiceLineBase = React.memo<InvoiceLineBaseProps>(({
  row,
  rows,
  item,
  isNew,
  twoColumn,
  dispatch,
  form,
  taxes,
  accountTypes,
  selectedContact,
  type
}) => {

  const [useAllAccounts, setUseAllAccounts] = useState(false);
  // each line keeps its own classes and enrolments, so other lines of the invoice can't replace them
  const [courseClasses, setCourseClasses] = useState<CourseClass[]>([]);
  const [courseClassEnrolments, setCourseClassEnrolments] = useState([]);
  const [currentDiscount, setCurrentDiscount] = useState<Discount | number>(null);
  const [selectedDiscount, setSelectedDiscount] = useState<Discount>(null);
  const [loading, setLoading] = useState(false);
  const [discountEachExTaxLocked, setDiscountEachExTaxLocked] = useState(false);

  const accountRef = useRef<any>(undefined);
  const lastEditedField = useRef<'priceEachExTax' | 'total'>(undefined);
  const valueOnFocus = useRef<number>(undefined);
  const feeOverridePriceEachExTax = useRef<number>(undefined);

  const plainAccounts = useAppSelector(state => state.plainSearchRecords.Account.items);

  const disableFinanceFileds = type !== "Quote" && !isNew;

  useEffect(() => {
    // ignore response of discount which is not on the line any more
    let outdated = false;

    if (row.discountId && typeof currentDiscount !== 'number' && currentDiscount?.id !== row.discountId) {
      setLoading(true);
      EntityService.getPlainRecords(
        'Discount',
        INVOICE_LINE_DISCOUNT_COLUMNS,
        `id is ${row.discountId} and ${INVOICE_LINE_DISCOUNT_AQL}`,
        1,
        0,
      )
      .then(({ rows }) => {
        if (outdated) return;
        const discount = rows?.length ? plainDiscountToAPIModel(rows.map(getCustomColumnsMap(INVOICE_LINE_DISCOUNT_COLUMNS))[0]) : null;
        setCurrentDiscount(discount);
        setSelectedDiscount(discount);
        setLoading(false);
      })
      .catch(e => {
        if (outdated) return;
        InstantFetchErrorHandler(dispatch, e);
        setLoading(false);
      });
    } else if (!row.discountId) {
      setCurrentDiscount(null);
      setSelectedDiscount(null);
    }

    return () => {
      outdated = true;
      setLoading(false);
    };
  }, [row.discountId]);

  useEffect(() => {
    // ignore response for a course which is not on the line any more
    let outdated = false;

    setCourseClasses([]);

    // class can't be changed on a saved invoice, its code is shown from the line
    if (row.courseId && !disableFinanceFileds) {
      EntityService.getPlainRecords('CourseClass', 'code', `course.id is ${row.courseId}`)
        .then(({ rows }) => {
          if (outdated) return;
          setCourseClasses(sortCourseClassesByCode(rows.map(r => ({ id: Number(r.id), code: r.values[0] }))));
        })
        .catch(e => {
          if (!outdated) InstantFetchErrorHandler(dispatch, e);
        });
    }

    return () => {
      outdated = true;
    };
  }, [row.courseId, disableFinanceFileds]);

  useEffect(() => {
    // ignore response for a class which is not on the line any more
    let outdated = false;

    setCourseClassEnrolments([]);

    // enrolment can't be changed on a saved invoice, its student is shown from the line
    if (row.courseClassId && !disableFinanceFileds) {
      EntityService.getPlainRecords(
        'Enrolment',
        'student.contact.lastName,student.contact.firstName,status',
        `courseClass.id == ${row.courseClassId}`,
        0,
        0,
        '',
        true
      )
        .then(({ rows }) => {
          if (outdated) return;
          setCourseClassEnrolments(rows.map(({ id, values }) => ({
            id: Number(id),
            label: `${values[0]}, ${values[1]} (${values[2]})`
          })));
        })
        .catch(e => {
          if (!outdated) InstantFetchErrorHandler(dispatch, e);
        });
    }

    return () => {
      outdated = true;
    };
  }, [row.courseClassId, disableFinanceFileds]);

  useEffect(() => {
    if (isNew) {
      const averageTotal = rows.reduce((pr, cur) => new Decimal(pr).plus(cur.total || 0), new Decimal(0)).toNumber();

      if (!isNaN(averageTotal)) {
        dispatch(change(form, "total", bankRounding(averageTotal)));
        dispatch(change(form, "paymentPlans[0].amount", bankRounding(averageTotal)));
      }
    }
  }, [form, item, rows, isNew, row.total]);

  useEffect(() => {
    if (currentDiscount && typeof currentDiscount !== 'number') {
      setDiscountEachExTaxLocked(true);
    }
  }, [currentDiscount]);

  const taxRate = useMemo(() => {
    const tax = taxes.find(t => t.id === row.taxId);

    return tax ? tax.rate : 0;
  }, [taxes, row.taxId]);

  const taxDisplayedAmount = useMemo(() => bankRounding(new Decimal(row.taxEach).mul(row.quantity || 1)), [row.taxEach, row.quantity]);

  const incomeAccountOptions = useMemo(() => accountTypes.income?.concat({
    id: USE_ALL_ACCOUNTS_FLAG as any,
    description: "Other...",
    accountCode: ""
  }) || [], [accountTypes]);

  const courseLinkHandler = () => {
    openCourseLink(row.courseId);
  };

  const onCourseNameChange =
    (value: Course) => {
      dispatch(change(form, `${item}.courseCode`, value ? value.code : null));
      dispatch(change(form, `${item}.courseId`, value ? value.id : null));
      dispatch(change(form, `${item}.courseClassId`, null));
      dispatch(change(form, `${item}.classCode`, null));
      dispatch(change(form, `${item}.enrolledStudent`, null));
      dispatch(change(form, `${item}.enrolmentId`, null));
    };

  const onClassCodeChange = id => {
    const courseClass = courseClasses.find(c => c.id === id);

    // label of the class is kept on the line, so it is shown while classes of the course are loading
    dispatch(change(form, `${item}.classCode`, courseClass ? courseClass.code : null));
    // enrolment of the previous class doesn't belong to the line any more
    dispatch(change(form, `${item}.enrolledStudent`, null));
    dispatch(change(form, `${item}.enrolmentId`, null));
  };

  const onEnrolmentIdChange =
    id => {
      const student = courseClassEnrolments.find(i => i.id === id);

      dispatch(change(form, `${item}.enrolledStudent`, student ? student.label : null));
    };

  const recalculateByTotal = (total: number, taxRate: number, discount: Discount | number, quantity = 1) => {
    const { priceEachExTax, discountAmount, taxEach } = getPriceAndDeductionsByTotal(
      getInvoiceLineTotalEach(total, quantity),
      taxRate,
      discount,
      row.priceEachExTax
    );

    dispatch(change(form, `${item}.taxEach`, taxEach));
    dispatch(change(form, `${item}.discountEachExTax`, discountAmount));
    dispatch(change(form, `${item}.priceEachExTax`, priceEachExTax));
  };

  const recalculateByPrice = (priceEachExTax: number, taxRate: number, discount: Discount | number, quantity = 1) => {
    const { total, discountEach, taxEach } = getTotalAndDeductionsByPrice( priceEachExTax, taxRate, discount);

    dispatch(change(form, `${item}.taxEach`, taxEach));
    dispatch(change(form, `${item}.discountEachExTax`, discountEach));
    dispatch(change(form, `${item}.total`, decimalMul(total, quantity)));
  };

  const recalculate = (
    total: number,
    priceEachExTax: number,
    qantity: number,
    taxRate: number,
    discount: Discount | number,
    byField: 'priceEachExTax' | 'total' = lastEditedField.current
  ) => {
    if (total === 0 && priceEachExTax === 0) {
      dispatch(change(form, `${item}.taxEach`, 0));
      dispatch(change(form, `${item}.discountEachExTax`, 0));
      return;
    }

    if (byField === 'total') {
      recalculateByTotal(total, taxRate, discount, qantity);
    }

    if (byField === 'priceEachExTax') {
      recalculateByPrice(priceEachExTax, taxRate, discount, qantity);
    }
  };

  // price or total becomes the last edited field only when its value is changed, not when the field is just focused
  const isChangedSinceFocus = (value: number) => Number(value || 0) !== Number(valueOnFocus.current || 0);

  const lineDiscount = getInvoiceLineDiscount(currentDiscount, row.discountEachExTax);

  const onPriceEachExTaxBlur = (e, value) => {
    if (!isChangedSinceFocus(value)) return;

    lastEditedField.current = 'priceEachExTax';
    recalculateByPrice(value, taxRate, lineDiscount, row.quantity);
  };

  const onDiscountEachExTaxBlur = (e, value) => {
    setCurrentDiscount(value || 0);

    // total typed in by user is kept
    if (lastEditedField.current === 'total' && typeof row.total === 'number') {
      recalculateByTotal(row.total, taxRate, value || 0, row.quantity);
      return;
    }

    recalculateByPrice(row.priceEachExTax, taxRate, value || 0, row.quantity);
  };

  const onTaxIdChange = value => {
    const tax = getCurrentTax(taxes, value);

    // line is not recalculated as tax free when tax is not known
    if (!tax) return;

    const byField = getInvoiceLineTaxChangeRecalculation(
      lineDiscount,
      discountEachExTaxLocked,
      lastEditedField.current,
      row.total,
      row.priceEachExTax
    );

    if (byField) {
      recalculate(row.total, row.priceEachExTax, row.quantity, tax.rate, lineDiscount, byField);
    }
  };

  const onQuantityBlur = (e, value) => {
    recalculateByPrice(row.priceEachExTax || 0, taxRate, lineDiscount, value);
  };

  const onTotalBlur = (e, total) => {
    if (!isChangedSinceFocus(total)) return;

    lastEditedField.current = 'total';
    recalculate(total, row.priceEachExTax, row.quantity, taxRate, lineDiscount);
  };

  const onIncomeAccountChange = v => {
    if (v === USE_ALL_ACCOUNTS_FLAG) {
      setTimeout(() => {
        dispatch(change(form, `${item}.incomeAccountId`, null));
        accountRef.current.focus();
      }, 300);
      setUseAllAccounts(true);
      return;
    }

    dispatch(change(form, `${item}.incomeAccountName`, useAllAccounts
      ? accountLabelCondition(plainAccounts.find(a => a.id === v))
      : accountLabelCondition(incomeAccountOptions.find(a => a.id === v))));

    if (selectedContact && selectedContact["taxOverride.id"]) return;
    const selectedAccount = accountTypes.income.find(item => item.id === v);
    const selectedAccountTaxId = selectedAccount && selectedAccount["tax.id"];

    // tax that is not known is not set, otherwise the line would be recalculated later as tax free
    if (selectedAccountTaxId && getCurrentTax(taxes, Number(selectedAccountTaxId))) {
      dispatch(change(form, `${item}.taxId`, Number(selectedAccountTaxId)));

      // the line is recalculated the same way as when tax type is changed in its field
      if (Number(selectedAccountTaxId) !== row.taxId) {
        onTaxIdChange(Number(selectedAccountTaxId));
      }
    }
  };

  const applyDiscount = (apiDiscount: Discount) => {
    const recalculation = getInvoiceLineDiscountRecalculation(
      currentDiscount,
      apiDiscount,
      row.priceEachExTax,
      lastEditedField.current,
      feeOverridePriceEachExTax.current,
      taxRate
    );

    setCurrentDiscount(apiDiscount);
    setSelectedDiscount(apiDiscount);
    dispatch(change(form, `${item}.discountName`, apiDiscount?.name || null));

    // removed discount leaves no amount behind, so it isn't used later as a typed in discount (see getInvoiceLineDiscount)
    if (!apiDiscount) {
      dispatch(change(form, `${item}.discountEachExTax`, 0));
    }

    switch (recalculation) {
      case 'feeOverrideTotal': {
        const {
          priceEachExTax, discountEachExTax, taxEach, total
        } = getFeeOverrideLineAmounts(apiDiscount, taxRate, row.quantity);

        feeOverridePriceEachExTax.current = priceEachExTax;
        dispatch(change(form, `${item}.taxEach`, taxEach));
        dispatch(change(form, `${item}.discountEachExTax`, discountEachExTax));
        dispatch(change(form, `${item}.priceEachExTax`, priceEachExTax));
        dispatch(change(form, `${item}.total`, total));
        break;
      }
      case 'byPrice':
        recalculateByPrice(row.priceEachExTax || 0, taxRate, apiDiscount, row.quantity);
        break;
      default:
        recalculate(row.total, row.priceEachExTax, row.quantity, taxRate, apiDiscount);
    }
  };

  const onDiscountIdChange = discount => {
    applyDiscount(typeof discount !== 'number' && discount ? plainDiscountToAPIModel(discount) : null);
  };

  const onDiscountEachExTaxLock = () => {
    if (!discountEachExTaxLocked && selectedDiscount) {
      applyDiscount(selectedDiscount);
    }
    setDiscountEachExTaxLocked(!discountEachExTaxLocked);
  };

  const hasFeeOverride =  typeof currentDiscount !== 'number' && currentDiscount?.discountType === 'Fee override' && discountEachExTaxLocked;

  return (
    <Grid container columnSpacing={3} rowSpacing={2} className="relative">
      <LoadingIndicator customLoading={loading}/>
      <Grid size={twoColumn ? 4 : 12}>
        <FormField
          type="text"
          name={`${item}.title`}
          label={$t('title')}
          disabled={disableFinanceFileds}
          required
        />
      </Grid>
      <Grid size={twoColumn ? 4 : 6}>
        <FormField
          type="number"
          name={`${item}.quantity`}
          label={$t('quantity')}
          normalize={normalizeNumberToPositive}
          onBlur={onQuantityBlur}
          disabled={disableFinanceFileds || loading}
          required
        />
      </Grid>

      <Grid size={twoColumn ? 4 : 6}>
        <FormField type="text" name={`${item}.unit`} label={$t('unit_egkg')} disabled={disableFinanceFileds} />
      </Grid>

      <Grid size={twoColumn ? 4 : 12}>
        <FormField
          type="select"
          name={`${item}.incomeAccountId`}
          label={$t('income_account')}
          disabled={disableFinanceFileds || loading}
          items={useAllAccounts ? accountTypes.all : incomeAccountOptions}
          defaultValue={row.incomeAccountName}
          selectValueMark="id"
          selectLabelCondition={accountLabelCondition}
          onChange={onIncomeAccountChange}
          inputRef={accountRef}
          required
        />
      </Grid>

      <Grid size={twoColumn ? 8 : 12}>
        <FormField
          type="multilineText"
          name={`${item}.description`}
          label={$t('description')}
          disabled={disableFinanceFileds}
        />
      </Grid>

      <Grid size={twoColumn ? 6 : 12}>
        <Grid container columnSpacing={3} rowSpacing={2}>
          <Grid size={12}>
            <div className="heading">{$t('assign_to_budget')}</div>
          </Grid>

          <Grid size={twoColumn ? 6 : 12}>
            <FormField
              type="remoteDataSelect"
              entity="Course"
              name={`${item}.courseName`}
              label={$t('course')}
              selectValueMark="name"
              selectLabelMark="name"
              selectFilterCondition={courseFilterCondition}
              defaultValue={row.courseName}
              labelAdornment={
                <LinkAdornment link={row.courseId} linkHandler={courseLinkHandler} disabled={!row.courseId} />
              }
              onInnerValueChange={onCourseNameChange}
              disabled={disableFinanceFileds}
              itemRenderer={CourseItemRenderer}
              rowHeight={55}
              allowEmpty
            />
          </Grid>

          <Grid size={twoColumn ? 6 : 12}>
            <FormField
              type="remoteDataSelect"
              entity="Discount"
              aqlColumns={INVOICE_LINE_DISCOUNT_COLUMNS}
              aqlFilter={INVOICE_LINE_DISCOUNT_AQL}
              label={$t('discount')}
              selectValueMark="id"
              selectLabelMark="name"
              name={`${item}.discountId`}
              defaultValue={row.discountName}
              onInnerValueChange={onDiscountIdChange}
              disabled={disableFinanceFileds || loading}
              labelAdornment={
                <LinkAdornment
                  link={row.discountId}
                  disabled={!row.discountId}
                  linkHandler={openDiscountsLink}
                />
              }
              allowEmpty
            />
          </Grid>

          <Grid size={twoColumn ? 6 : 12}>
            <FormField
              type="select"
              name={`${item}.courseClassId`}
              label={$t('class_code')}
              defaultValue={row.classCode}
              selectValueMark="id"
              selectLabelMark="code"
              disabled={disableFinanceFileds || !row.courseId}
              onChange={onClassCodeChange}
              items={courseClasses}
              allowEmpty
            />
          </Grid>

          <Grid size={twoColumn ? 6 : 12}>
            <FormField
              type="select"
              name={`${item}.enrolmentId`}
              label={$t('enrolled_student')}
              selectValueMark="id"
              defaultValue={row.enrolledStudent}
              disabled={disableFinanceFileds || !row.courseClassId}
              onChange={onEnrolmentIdChange}
              items={courseClassEnrolments}
              allowEmpty
            />
          </Grid>
        </Grid>
      </Grid>

      <Grid container size={twoColumn ? 6 : 12} columnSpacing={3} rowSpacing={2} className={twoColumn ? undefined : "pt-2"}>
        <Grid size={12}>
          <div className="heading">{$t('amount')}</div>
        </Grid>

        <Grid size={twoColumn ? 6 : 12}>
          <FormField
            type="money"
            name={`${item}.priceEachExTax`}
            label={$t('price_each_extax')}
            onBlur={onPriceEachExTaxBlur}
            onFocus={() => valueOnFocus.current = row.priceEachExTax}
            disabled={disableFinanceFileds || loading}
          />
        </Grid>

        <Grid size={twoColumn ? 6 : 12}>
          <FormField
            type="money"
            name={`${item}.discountEachExTax`}
            label={$t('discount_each_extax')}
            onBlur={onDiscountEachExTaxBlur}
            labelAdornment={<IconButton className="inputAdornmentButton" onClick={onDiscountEachExTaxLock} disabled={disableFinanceFileds || loading}>
              {discountEachExTaxLocked ? <Lock className="inputAdornmentIcon" /> : <LockOpen className="inputAdornmentIcon" />}
            </IconButton>}
            disabled={disableFinanceFileds || discountEachExTaxLocked || loading}
          />
        </Grid>

        <Grid size={twoColumn ? 6 : 12}>
          <FormField
            type="select"
            name={`${item}.taxId`}
            label={$t('tax_type')}
            selectValueMark="id"
            selectLabelMark="code"
            onChange={onTaxIdChange}
            disabled={disableFinanceFileds || loading}
            items={taxes || []}
            required={isNew}
          />
        </Grid>

        <Grid size={twoColumn ? 6 : 12}>
          <Uneditable
            label={$t('tax_amount')}
            value={taxDisplayedAmount}
            money
          />
        </Grid>
      </Grid>

      <Grid size={12}>
        <div className="centeredFlex justify-content-end pr-0-5 mb-1">
          <Typography variant="subtitle2" noWrap>
            {$t('total')}
          </Typography>
          <Typography variant="body2" color="textSecondary" className="pl-1" component="div">
            <FormField
              type="money"
              name={`${item}.total`}
              disabled={disableFinanceFileds || hasFeeOverride || loading}
              defaultValue={row.total}
              onFocus={() => valueOnFocus.current = row.total}
              onBlur={onTotalBlur}
              inline
            />
          </Typography>
        </div>
      </Grid>
    </Grid>
  );
});

const mapStateToProps = (state: State) => ({
  selectedContact: state.invoices.selectedContact
});

export const InvoiceLines = connect(mapStateToProps)(InvoiceLineBase);
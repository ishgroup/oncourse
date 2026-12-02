import { DataResponse } from '@api/model';
import { createStore } from 'redux';
import EntityService from '../../js/common/services/EntityService';
import { addContact, addItem, updateClassItem } from '../../js/containers/checkout/actions';
import { checkoutReducer } from '../../js/containers/checkout/reducers';
import { mapPlainCourseFromUrlId, processCheckoutCourseClassId } from "../../js/containers/checkout/utils";

const courseClassResponse = {
  rows: [{ id: 69, values: [
    'Animal care', 'ACM20121', 'DEMO15', '100', null, null, '10', 'A1', 'Gippsland', 'Australia/Melbourne',
    '[]', '[]', '[]', '[]', 'true', 'Standard', null, 'null', '[]', null, null, '15'
  ] }]
} as DataResponse;

const courseResponse = { rows: [{ id: 15, values: ['ACM20121', 'Animal care', 'false'] }] } as DataResponse;

const makeClassPrefill = () => {
  const store = createStore(checkoutReducer);
  const options: Parameters<typeof processCheckoutCourseClassId>[1] = {
    getItems: () => store.getState().items,
    isCurrent: () => true,
    onCourseSelected: jest.fn(),
    addSelectedItem: item => store.dispatch(addItem(item)),
    updateSelectedClass: item => store.dispatch(updateClassItem(item)),
    getClassPaymentPlans: jest.fn(),
    dispatch: store.dispatch
  };
  return { store, options };
};

describe("Checkout utils tests", () => {
  test("mapPlainCourseFromUrlId test", () => {
    const result = mapPlainCourseFromUrlId({}, {});
    expect(result).toMatchObject({
      checked: true,
      paymentPlans: [],
      priceExTax: 0,
      tax: 0,
      taxAmount: 0,
      type: "course",
      priceOverriden: null,
      discount: null,
      discounts: [],
      discountExTax: 0,
      studyReason: "Not stated"
    });
  });

  test('repeated and overlapping class-link prefill keeps one class in the cart and learner summary', async () => {
    const lookup = jest.spyOn(EntityService, 'getPlainRecords')
      .mockImplementation(async entity => entity === 'CourseClass' ? courseClassResponse : courseResponse);
    try {
      const { store, options } = makeClassPrefill();
      const otherClass = { id: 7, type: 'course', courseId: 15, class: { id: 70 }, price: 175 };
      store.dispatch(addItem(otherClass));
      store.dispatch(addContact({ id: 12, firstName: 'Test', lastName: 'Learner' }));

      await Promise.all([processCheckoutCourseClassId('69', options), processCheckoutCourseClassId('69', options)]);
      await processCheckoutCourseClassId('69', options);

      const state = store.getState();
      expect(state.items.map(item => item.class.id)).toEqual([70, 69]);
      expect(state.items[0]).toEqual(otherClass);
      expect(state.summary.list[0].items.map(item => item.class.id)).toEqual([70, 69]);
      expect(options.onCourseSelected).toHaveBeenCalledTimes(1);
      expect(options.getClassPaymentPlans).toHaveBeenCalledTimes(1);
      expect(lookup).toHaveBeenCalledTimes(4);
    } finally {
      lookup.mockRestore();
    }
  });

  test('a class lookup from a departed checkout cannot add to a later cart', async () => {
    let finish: (data: DataResponse) => void;
    const lookup = jest.spyOn(EntityService, 'getPlainRecords')
      .mockImplementation(() => new Promise(resolve => { finish = resolve; }));
    try {
      const { store, options } = makeClassPrefill();
      let current = true;
      const pending = processCheckoutCourseClassId('69', { ...options, isCurrent: () => current });
      current = false;
      finish(courseClassResponse);
      await pending;

      expect(store.getState().items).toEqual([]);
      expect(options.getClassPaymentPlans).not.toHaveBeenCalled();
      expect(lookup).toHaveBeenCalledTimes(1);
    } finally {
      lookup.mockRestore();
    }
  });
});

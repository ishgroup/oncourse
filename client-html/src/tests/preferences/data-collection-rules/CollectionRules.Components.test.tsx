import * as React from "react";
import { Route, Routes } from "react-router-dom";
import { defaultComponents } from "../../common/Default.Components";
import CollectionRulesForm, { DATA_COLLECTION_RULES_FORM }
  from "../../../js/containers/preferences/containers/data-collection-rules/components/CollectionRulesForm";

describe("Virtual rendered CollectionRules", () => {
  defaultComponents({
    entity: DATA_COLLECTION_RULES_FORM,
    // TestEntry provides the router; the route provides the form params
    View: props => (
      <Routes location={`/preferences/collectionRules/edit/${props.item.id}`}>
        <Route path="/preferences/collectionRules/:action/:id?" element={<CollectionRulesForm {...props} />} />
      </Routes>
    ),
    record: mockedApi => mockedApi.db.dataCollectionRules,
    defaultProps: ({ initialValues, mockedApi }) => {
      const value = initialValues[0];

      return {
        form: DATA_COLLECTION_RULES_FORM,
        initialValues: value,
        values: value,
        value,
        item: value,
        collectionForms: mockedApi.db.dataCollectionForms,
        collectionRules: initialValues,
        fetch: false,
        onSubmit: jest.fn()
      };
    },
    render: ({ screen, initialValues, fireEvent }) => {
      const rule = initialValues[0];

      expect(screen.getByRole(DATA_COLLECTION_RULES_FORM)).toHaveFormValues({
        name: rule.name,
        enrolmentFormName: rule.enrolmentFormName,
        applicationFormName: rule.applicationFormName,
        payerFormName: rule.payerFormName,
        waitingListFormName: rule.waitingListFormName,
        parentFormName: rule.parentFormName,
        productFormName: rule.productFormName,
        voucherFormName: rule.voucherFormName,
        membershipFormName: rule.membershipFormName,
      });

      fireEvent.click(screen.getByTestId('appbar-submit-button'));
    }
  });
});

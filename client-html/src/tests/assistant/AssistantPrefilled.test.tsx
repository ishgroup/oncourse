/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import { act, fireEvent, render, screen } from '@testing-library/react';
import * as React from 'react';
import { reduxForm } from 'redux-form';
import FormField from '../../js/common/components/form/formFields/FormField';
import { LIST_EDIT_VIEW_FORM_NAME } from '../../js/common/components/list-view/constants';
import TestStore from '../../js/constants/Store';
import { assistantLinkOpened, clearAssistantPrefill } from '../../js/containers/assistant/actions';
import {
  AssistantPrefilledMark,
  AssistantPrefilledNotice
} from '../../js/containers/assistant/components/AssistantPrefilled';
import { TestEntry } from '../TestEntry';

const HINT = "Prefilled by onCourse Assistant";

const refundCard: AssistantCard = {
  type: "link",
  title: "Open refund for Invoice 304",
  route: "/paymentOut/new?invoiceId=11",
  screen: "refund",
  entity: "Invoice",
  entityId: 11,
  prefilledFields: ["payeeName", "invoices", "amount"]
};

const checkoutCard: AssistantCard = {
  type: "link",
  title: "Open checkout for Jane Smith",
  route: "/checkout?contactId=1",
  screen: "checkout",
  entity: "Contact",
  entityId: 1,
  prefilledFields: ["contact"]
};

const Fields = () => (
  <>
    <FormField type="text" name="amount" label="Amount paid" />
    <FormField type="text" name="privateNotes" label="Private notes" />
  </>
);

const EditViewForm = reduxForm<any, any>({ form: LIST_EDIT_VIEW_FORM_NAME })(Fields);

const OtherForm = reduxForm<any, any>({ form: "OtherForm" })(Fields);

const openLink = (card: AssistantCard) => act(() => {
  TestStore.dispatch(assistantLinkOpened(card));
});

describe("Fields prefilled by the onCourse Assistant", () => {
  afterEach(() => {
    act(() => {
      TestStore.dispatch(clearAssistantPrefill());
    });
  });

  it("marks the prefilled parts of a screen", () => {
    openLink(refundCard);

    render(
      <TestEntry>
        <AssistantPrefilledMark field="payeeName"><span>Jane Smith</span></AssistantPrefilledMark>
        <AssistantPrefilledMark field="refundableId"><span>Refundable payment</span></AssistantPrefilledMark>
      </TestEntry>
    );

    expect(screen.getAllByText(HINT)).toHaveLength(1);
    expect(screen.getByText("Jane Smith").closest("[data-assistant-prefilled]")).toHaveAttribute("data-assistant-prefilled", "payeeName");
    expect(screen.getByText("Refundable payment").closest("[data-assistant-prefilled]")).toBeNull();
  });

  it("marks the prefilled fields of an edit view, and only those", () => {
    openLink(refundCard);

    const { container } = render(
      <TestEntry>
        <EditViewForm />
      </TestEntry>
    );

    const marked = Array.from(container.querySelectorAll("[data-assistant-prefilled]"));
    expect(marked.map(element => element.getAttribute("data-assistant-prefilled"))).toEqual(["amount"]);
    expect(screen.getAllByText(HINT)).toHaveLength(1);
  });

  it("keeps the input of a field, and its focus, when the mark comes and goes", () => {
    const { container } = render(
      <TestEntry>
        <EditViewForm />
      </TestEntry>
    );
    const amount = () => container.querySelector("[data-assistant-prefilled]")?.querySelector("input");
    const input = container.querySelector("input");
    act(() => {
      input.focus();
    });

    openLink(refundCard);
    expect(amount()).toBe(input);
    expect(document.activeElement).toBe(input);

    act(() => {
      TestStore.dispatch(clearAssistantPrefill());
    });
    expect(container.querySelector("[data-assistant-prefilled]")).toBeNull();
    expect(container.querySelector("input")).toBe(input);
    expect(document.activeElement).toBe(input);
  });

  it("marks nothing in other forms, or when nothing was prefilled", () => {
    openLink(refundCard);
    const { container, unmount } = render(
      <TestEntry>
        <OtherForm />
      </TestEntry>
    );
    expect(container.querySelector("[data-assistant-prefilled]")).toBeNull();
    unmount();

    act(() => {
      TestStore.dispatch(clearAssistantPrefill());
    });
    render(
      <TestEntry>
        <EditViewForm />
      </TestEntry>
    );
    expect(screen.queryByText(HINT)).not.toBeInTheDocument();
  });

  it("tells that checkout was prefilled until the user dismisses it", () => {
    openLink(checkoutCard);

    render(
      <TestEntry>
        <AssistantPrefilledNotice screen="checkout" />
      </TestEntry>
    );

    expect(screen.getByRole("status")).toHaveTextContent("Prefilled by onCourse Assistant: review it before you save");

    fireEvent.click(screen.getByRole("button", { name: "Close" }));

    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(TestStore.getState().assistant.prefill).toBeNull();
  });

  it("tells nothing on other screens", () => {
    openLink(refundCard);

    render(
      <TestEntry>
        <AssistantPrefilledNotice screen="checkout" />
      </TestEntry>
    );

    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });
});

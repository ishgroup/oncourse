/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import EntityService from '../../../js/common/services/EntityService';
import { prefillInvoiceContact } from '../../../js/containers/entities/invoices/utils/prefillContact';

const JANE = {
  id: "7",
  values: ["Jane", "Smith", "", "jane@example.com", "", "1 Main St", "Sydney", "NSW", "2000", "30", "", "Jane Smith", "7"]
};

describe("Contact of a new invoice opened with ?contactId=", () => {
  let respond: (response: any) => void;
  let fail: (error: any) => void;

  const handlers = (current: { shown: boolean }) => ({
    isCurrent: () => current.shown,
    apply: jest.fn(),
    done: jest.fn(),
    notFound: jest.fn(),
    failed: jest.fn()
  });

  beforeEach(() => {
    jest.spyOn(EntityService, "getPlainRecords").mockImplementation(() => new Promise((resolve, reject) => {
      respond = resolve;
      fail = reject;
    }) as any);
  });

  afterEach(() => {
    jest.restoreAllMocks();
  });

  it("is chosen as if the user picked them, and the route stops prefilling", async () => {
    const current = { shown: true };
    const h = handlers(current);
    const lookup = prefillInvoiceContact(7, h);

    respond({ rows: [JANE] });
    await lookup;

    expect(EntityService.getPlainRecords).toHaveBeenCalledWith("Contact", expect.any(String), "id is 7", 1);
    expect(h.apply).toHaveBeenCalledWith(expect.objectContaining({ fullName: "Jane Smith", suburb: "Sydney", invoiceTerms: "30" }));
    expect(h.done).toHaveBeenCalled();
  });

  it("leaves another invoice the user moved to before the lookup ended untouched", async () => {
    const current = { shown: true };
    const h = handlers(current);
    const lookup = prefillInvoiceContact(7, h);

    // the user opens another invoice
    current.shown = false;
    respond({ rows: [JANE] });
    await lookup;

    expect(h.apply).not.toHaveBeenCalled();
    expect(h.done).not.toHaveBeenCalled();
    expect(h.notFound).not.toHaveBeenCalled();
  });

  it("stops prefilling when there is no such contact", async () => {
    const h = handlers({ shown: true });
    const lookup = prefillInvoiceContact(7, h);

    respond({ rows: [] });
    await lookup;

    expect(h.notFound).toHaveBeenCalled();
    expect(h.done).toHaveBeenCalled();
    expect(h.apply).not.toHaveBeenCalled();
  });

  it("stops prefilling on 404, and keeps prefilling on other failures so that a refresh tries again", async () => {
    const notFound = handlers({ shown: true });
    const missing = prefillInvoiceContact(7, notFound);
    fail({ status: 404, data: {} });
    await missing;
    expect(notFound.done).toHaveBeenCalled();
    expect(notFound.failed).toHaveBeenCalled();

    const unavailable = handlers({ shown: true });
    const down = prefillInvoiceContact(7, unavailable);
    fail({ status: 503, data: {} });
    await down;
    expect(unavailable.done).not.toHaveBeenCalled();
    expect(unavailable.failed).toHaveBeenCalledWith({ status: 503, data: {} });
  });

  it("reports no failure after the user moved on", async () => {
    const current = { shown: true };
    const h = handlers(current);
    const lookup = prefillInvoiceContact(7, h);

    current.shown = false;
    fail({ status: 503, data: {} });
    await lookup;

    expect(h.failed).not.toHaveBeenCalled();
  });
});

/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { samePath, showsRoute } from '../../js/containers/assistant/utils/links';

const location = (path: string) => {
  const [pathname, search = ""] = path.split("?");
  return { pathname, search: search ? `?${search}` : "" };
};

describe("Routes of the onCourse Assistant's links", () => {
  it("are shown by the same path and query", () => {
    expect(showsRoute(location("/paymentOut/new?invoiceId=11"), "/paymentOut/new?invoiceId=11")).toBe(true);
    expect(showsRoute(location("/contact/1"), "/contact/1")).toBe(true);
  });

  it("are shown whatever the order and the encoding of the query, a trailing slash or a hash", () => {
    const route = "/lead/new?contactId=1&contactName=Jane+Smith";

    expect(showsRoute(location("/lead/new?contactName=Jane%20Smith&contactId=1"), route)).toBe(true);
    expect(showsRoute(location("/lead/new/?contactId=%31&contactName=Jane+Smith"), route)).toBe(true);
    expect(showsRoute(location("/lead/new?contactId=1&contactName=Jane+Smith"), `${route}#notes`)).toBe(true);
  });

  it("aren't shown by another path or other query parameters", () => {
    const route = "/paymentOut/new?invoiceId=11";

    expect(showsRoute(location("/paymentOut/new?invoiceId=12"), route)).toBe(false);
    expect(showsRoute(location("/paymentOut/new"), route)).toBe(false);
    expect(showsRoute(location("/paymentOut/new?invoiceId=11&contactId=1"), route)).toBe(false);
    expect(showsRoute(location("/paymentIn/new?invoiceId=11"), route)).toBe(false);
  });

  it("compare paths decoded and without a trailing slash", () => {
    expect(samePath("/paymentOut/new/", "/paymentOut/new")).toBe(true);
    expect(samePath("/class/%31", "/class/1")).toBe(true);
    expect(samePath("/", "/")).toBe(true);
    expect(samePath("/class/1", "/class/12")).toBe(false);
    expect(samePath("/class/%E0%A4%A", "/class/%E0%A4%A")).toBe(true);
  });
});

/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { navigate } from '../../js/constants/Navigation';
import {
  LINK_WAIT_MS, onceLinkShown, samePath, showsRoute, stopWaitingForLink
} from '../../js/containers/assistant/utils/links';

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

describe("Waiting for a link of the onCourse Assistant to open", () => {
  const ROUTE = "/paymentOut/new?invoiceId=304";

  let opened: jest.Mock;

  beforeEach(() => {
    // no app router is rendered: the navigation of epics and utils uses a memory router
    navigate("/class");
    opened = jest.fn();
  });

  afterEach(() => {
    stopWaitingForLink();
  });

  it("calls back once the route is shown", () => {
    onceLinkShown(ROUTE, opened);
    expect(opened).not.toHaveBeenCalled();

    navigate(ROUTE);

    expect(opened).toHaveBeenCalledTimes(1);
    // and only once
    navigate("/class");
    navigate(ROUTE);
    expect(opened).toHaveBeenCalledTimes(1);
  });

  it("calls back when the route is shown written another way", () => {
    onceLinkShown(ROUTE, opened);

    // a trailing slash, an encoded value and a hash
    navigate("/paymentOut/new/?invoiceId=%33%30%34#top");

    expect(opened).toHaveBeenCalledTimes(1);
  });

  it("keeps waiting while the app replaces the location", () => {
    onceLinkShown(ROUTE, opened);

    // e.g. a screen dropping a query parameter it has read
    navigate("/class?tab=1", { replace: true });
    navigate(ROUTE);

    expect(opened).toHaveBeenCalledTimes(1);
  });

  it("stops waiting when the user goes elsewhere first", () => {
    onceLinkShown(ROUTE, opened);

    navigate("/contact");
    navigate(ROUTE);

    expect(opened).not.toHaveBeenCalled();
  });

  it("stops waiting when the user goes back", () => {
    navigate("/contact");
    onceLinkShown(ROUTE, opened);

    navigate(-1);
    navigate(ROUTE);

    expect(opened).not.toHaveBeenCalled();
  });

  it("stops waiting when told to, or when the user follows another link", () => {
    onceLinkShown(ROUTE, opened);
    stopWaitingForLink();
    navigate(ROUTE);
    expect(opened).not.toHaveBeenCalled();

    navigate("/class");
    const other = jest.fn();
    onceLinkShown(ROUTE, opened);
    onceLinkShown("/contact/1", other);
    navigate(ROUTE);
    expect(opened).not.toHaveBeenCalled();
    expect(other).not.toHaveBeenCalled();
  });

  it("stops waiting after a while", () => {
    jest.useFakeTimers();
    try {
      onceLinkShown(ROUTE, opened);
      jest.advanceTimersByTime(LINK_WAIT_MS);
      navigate(ROUTE);
      expect(opened).not.toHaveBeenCalled();
    } finally {
      jest.useRealTimers();
    }
  });
});

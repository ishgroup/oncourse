/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import Categories from "../../../js/model/user-roles";

describe("User roles categories", () => {
  it("has the onCourse Assistant row with Hide, View and Edit only", () => {
    const rows = Categories.reduce((all, c) => all.concat(c.permissions), []).filter(p => p.name === "onCourse Assistant");

    expect(rows).toHaveLength(1);
    expect(rows[0].checkbox).toBe(false);
    expect(rows[0].alwaysAllowed).toBeUndefined();
    expect(rows[0].neverAllowed).toEqual(["Print", "Create", "Delete"]);
  });
});

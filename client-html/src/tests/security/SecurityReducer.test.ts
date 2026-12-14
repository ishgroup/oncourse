/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { CLEAR_USER_PASSWORD } from "../../js/containers/security/actions";
import { securityReducer } from "../../js/containers/security/reducers";

describe("Security reducer", () => {
  it("CLEAR_USER_PASSWORD should clear the generated password", () => {
    const state = { users: [], newPassword: "generated-password" };

    const result = securityReducer(state, { type: CLEAR_USER_PASSWORD });

    expect(result.newPassword).toBeUndefined();
    expect(result.users).toBe(state.users);
  });
});

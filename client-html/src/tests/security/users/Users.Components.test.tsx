/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render } from "@testing-library/react";
import * as React from "react";
import TestStore from "../../../js/constants/Store";
import { CLEAR_USER_PASSWORD } from "../../../js/containers/security/actions";
import Users from "../../../js/containers/security/containers/users/Users";
import { TestEntry } from "../../TestEntry";

describe("Users", () => {
  afterEach(() => {
    jest.restoreAllMocks();
  });

  it("clears the generated password when leaving the screen", () => {
    const dispatch = jest.spyOn(TestStore, "dispatch");

    const state = {
      security: {
        ...TestStore.getState().security,
        newPassword: "generated-password"
      }
    };

    const { unmount } = render(
      <TestEntry state={state}>
        <Users />
      </TestEntry>
    );

    dispatch.mockClear();

    unmount();

    expect(dispatch).toHaveBeenCalledWith({ type: CLEAR_USER_PASSWORD });
  });
});

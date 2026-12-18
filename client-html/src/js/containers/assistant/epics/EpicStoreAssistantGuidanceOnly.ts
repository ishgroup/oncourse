/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { Epic, ofType } from "redux-observable";
import { merge, Observable } from "rxjs";
import { filter, ignoreElements, map, tap } from "rxjs/operators";
import { GET_IS_LOGGED_FULFILLED } from "../../preferences/actions";
import { ASSISTANT_SET_GUIDANCE_ONLY } from "../actions";
import { storeGuidanceOnly } from "../utils/guidanceStorage";

// Keeps Guidance only in session storage, so it stays on after a reload of the tab; logout turns it off for the next user
export const EpicStoreAssistantGuidanceOnly: Epic<any, any> = (action$: Observable<any>): Observable<any> => merge(
  action$.pipe(ofType(ASSISTANT_SET_GUIDANCE_ONLY), map((action: any): boolean => Boolean(action.payload))),
  action$.pipe(ofType(GET_IS_LOGGED_FULFILLED), filter((action: any) => action.payload === false), map((): boolean => false))
).pipe(
  tap((on: boolean) => storeGuidanceOnly(on)),
  ignoreElements()
);

/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard, SearchError } from '@api/model';
import { buildListUrlSearch } from '../../../common/components/list-view/utils/listSearchUtils';
import { navigate } from '../../../constants/Navigation';

/**
 * @return true if the card is a filter card with a list route inside the app and a search
 */
export const isFilterCard = (card: AssistantCard): boolean => card?.type === "filter"
  && typeof card.route === "string" && /^\/[A-Za-z]+$/.test(card.route)
  && typeof card.search === "string" && Boolean(card.search.trim());

/**
 * The route that opens the list with the search, as a list's own url carries it, e.g. /class?search=isCancelled%20is%20true.
 * The url holds the search alone, so the list shows what it matches: the list's default filters and tags don't apply.
 */
export const filteredListRoute = (route: string, search: string): string => `${route}${buildListUrlSearch("", {
  search,
  filter: "",
  tags: "",
  checkedChecklists: "",
  uncheckedChecklists: ""
})}`;

/**
 * Opens the list with the search, as a link to the list with a search does. The list reads the search from its url;
 * nothing is saved, neither a filter nor the list's settings.
 */
export const openFilteredList = (route: string, search: string) => {
  navigate(filteredListRoute(route, search));
};

/**
 * @return the AQL compiler error as shown under the card, with where it is when the compiler tells it
 */
export const describeSearchError = (error: SearchError): string => (typeof error.line === "number" && typeof error.position === "number"
  ? `${error.message} (${error.line}:${error.position})`
  : error.message);

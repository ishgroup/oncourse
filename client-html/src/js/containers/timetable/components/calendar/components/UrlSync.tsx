import { useContext, useEffect, useRef } from 'react';
import { useHistory, useLocation, useRouteMatch } from 'react-router';
import { updateHistory } from '../../../../../common/utils/common';
import { TimetableContext } from '../../../Timetable';
import { getGippslandClassTimetableSearch } from '../../../utils/classTimetableLaunch';

export default function UrlSync() {
  const { targetDay, calendarMode } = useContext(TimetableContext);
  const location = useLocation();
  const { url } = useRouteMatch();
  const history = useHistory();

  const params = new URLSearchParams(location.search);
  const classTimetable = useRef(Boolean(getGippslandClassTimetableSearch(location.pathname, params)));
  const initialised = useRef(false);

  useEffect(() => {
    if (!classTimetable.current) return;

    const current = history.location;
    const currentParams = new URLSearchParams(current.search);
    // A class link already created the history entry, so initialise that entry in place.
    const replace = !initialised.current;
    initialised.current = true;
    if (currentParams.get('calendarMode') === calendarMode && currentParams.get('selectedDate') === targetDay) return;

    currentParams.set('calendarMode', calendarMode);
    currentParams.set('selectedDate', targetDay);
    if (replace) history.replace({ ...current, search: currentParams.toString() });
    else updateHistory(currentParams, url);
  }, [calendarMode, history, targetDay, url]);

  useEffect(() => {
    if (classTimetable.current) return;
    const calendarModeUrl = params.get("calendarMode");
    if (calendarModeUrl !== calendarMode) {
      params.set("calendarMode", calendarMode);
      updateHistory(params, url);
    }
  }, [calendarMode]);

  useEffect(() => {
    if (classTimetable.current) return;
    const selectedDateCurrent = params.get('selectedDate');
    if (selectedDateCurrent !== targetDay) {
      params.set("selectedDate", targetDay);
      updateHistory(params, url);
    }
  }, [targetDay]);
  return null;
}

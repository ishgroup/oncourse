/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { getMenuTags } from 'ish-ui';
import { Epic } from 'redux-observable';
import FetchErrorHandler from '../../../../common/api/fetch-errors-handlers/FetchErrorHandler';
import { setListMenuTags } from '../../../../common/components/list-view/actions';

import * as EpicUtils from '../../../../common/epics/EpicUtils';
import { GET_ENTITY_TAGS_REQUEST_FULFILLED } from '../../../tags/actions';
import TagsService from '../../../tags/services/TagsService';
import { GET_COURSE_CLASS_TAGS } from '../actions';

const request: EpicUtils.Request<any, never> = {
  type: GET_COURSE_CLASS_TAGS,
  forListView: true,
  getData: async () => {
    const [courseClassTags, courseTags, checklists] = await Promise.all([
      TagsService.getTags("CourseClass"),
      TagsService.getTags("Course"),
      TagsService.getChecklists("CourseClass")
    ]);

    return { courseClassTags, courseTags, checklists };
  },
  processData: ({ courseClassTags, courseTags, checklists }) => {
    const menuTags = getMenuTags(courseClassTags, [], null, null, "CourseClass")
      .concat(getMenuTags(courseTags, [], "Courses", null, "Course", "course"));

    const checkedChecklists = getMenuTags(checklists, []);
    const uncheckedChecklists = [...checkedChecklists];

    return [
      setListMenuTags(
        menuTags,
        checkedChecklists,
        uncheckedChecklists
      ),
      {
        type: GET_ENTITY_TAGS_REQUEST_FULFILLED,
        payload: { tags: courseClassTags, entityName: "CourseClass" }
      }
    ];
  },
  processError: response => FetchErrorHandler(response, "Failed to get contact tags")
};

export const EpicGetCourseClassTags: Epic<any, any> = EpicUtils.Create(request);

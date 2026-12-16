/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { CourseClass } from '@api/model';
import { sortCourseClassesByCode } from '../../../js/containers/entities/invoices/utils';

const codesOf = (courseClasses: CourseClass[]) => courseClasses.map(c => c.code);

const classes = (...codes: string[]): CourseClass[] => codes.map((code, index) => ({ id: index + 1, code }));

describe('sortCourseClassesByCode', () => {
  it('sorts numeric codes in number order', () => {
    expect(codesOf(sortCourseClassesByCode(classes('10', '2', '1')))).toEqual(['1', '2', '10']);
  });

  it('sorts numbers inside codes in number order, case ignored', () => {
    expect(codesOf(sortCourseClassesByCode(classes('b-1', 'A-10', 'a-2', 'Dana-4'))))
      .toEqual(['a-2', 'A-10', 'b-1', 'Dana-4']);
  });

  it('keeps classes without code', () => {
    expect(codesOf(sortCourseClassesByCode(classes('B', null, 'A')))).toEqual([null, 'A', 'B']);
  });

  it('does not change the given array', () => {
    const given = classes('2', '1');

    sortCourseClassesByCode(given);

    expect(codesOf(given)).toEqual(['2', '1']);
  });
});

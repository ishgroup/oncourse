/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { render, screen } from '@testing-library/react';
import * as React from 'react';
import AssistantReplyText from '../../js/containers/assistant/components/AssistantReplyText';
import { TestEntry } from '../TestEntry';

const renderText = (text: string) => render(
  <TestEntry>
    <div data-testid="bubble"><AssistantReplyText text={text} /></div>
  </TestEntry>
);

const bubble = () => screen.getByTestId("bubble");

const items = () => screen.getAllByRole("listitem").map(item => item.textContent);

describe("Text of the onCourse Assistant's reply", () => {
  it("shows plain text as it is", () => {
    const text = "Two classes start today.\n\nSee you - soon, 2 * 3 ** 2 and a**b.\n";
    renderText(text);

    expect(bubble().textContent).toBe(text);
    expect(bubble().children).toHaveLength(0);
  });

  it("shows bold text", () => {
    renderText("**HLTAID011-04** starts on **Sat 19 Dec** at 9am.");

    expect(bubble().textContent).toBe("HLTAID011-04 starts on Sat 19 Dec at 9am.");
    expect(Array.from(bubble().querySelectorAll("strong")).map(bold => bold.textContent)).toEqual(["HLTAID011-04", "Sat 19 Dec"]);
  });

  it("shows a bulleted list between its text, without the empty lines around it", () => {
    renderText("I found:\n\n- **EXCEL-2**: 3 places\n- WHS-1\n\nWhich one?");

    expect(screen.getByRole("list").tagName).toBe("UL");
    expect(items()).toEqual(["EXCEL-2: 3 places", "WHS-1"]);
    expect(bubble().firstChild.textContent).toBe("I found:");
    expect(bubble().lastChild.textContent).toBe("Which one?");
  });

  it("shows a numbered list, also with empty lines between its items, and goes on counting after other text", () => {
    renderText("1. Open the class.\n\n2. Choose Cancel.\nIt asks you:\n3. Click Confirm.");

    const lists = screen.getAllByRole("list");
    expect(lists.map(list => [list.tagName, list.getAttribute("start")])).toEqual([["OL", "1"], ["OL", "3"]]);
    expect(items()).toEqual(["Open the class.", "Choose Cancel.", "Click Confirm."]);
    expect(bubble()).toHaveTextContent("It asks you:");
  });

  it("keeps HTML, links and other markdown as text", () => {
    const text = "<img src=x onerror=alert(1)> [Open](https://example.com) # Title `code` https://example.com";
    renderText(`${text}\n- <b>item</b>`);

    expect(bubble()).toHaveTextContent(text);
    expect(items()).toEqual(["<b>item</b>"]);
    expect(bubble().querySelector("img, a, b, code, h1")).toBeNull();
  });
});

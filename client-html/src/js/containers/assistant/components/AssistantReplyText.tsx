/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { makeAppStyles } from 'ish-ui';
import React from 'react';

const useStyles = makeAppStyles()(theme => ({
  list: {
    margin: theme.spacing(0.5, 0),
    paddingLeft: theme.spacing(2.5)
  }
}));

const BOLD = /\*\*(\S(?:.*?\S)?)\*\*/;

const BULLET = /^ *- +(.+)$/;

const NUMBERED = /^ *(\d{1,3})\. +(.+)$/;

interface TextBlock {
  text: string;
}

interface ListBlock {
  ordered: boolean;
  // the number of the first item
  start: number;
  items: string[];
}

type Block = TextBlock | ListBlock;

const isList = (block: Block): block is ListBlock => Boolean(block) && "items" in block;

/**
 * @return the text as plain text and lists; the empty lines around a list and between its items go, as it has margins
 */
export const replyBlocks = (text: string): Block[] => {
  const blocks: Block[] = [];
  let lines: string[] = [];

  const endText = () => {
    if (isList(blocks[blocks.length - 1])) {
      while (lines.length && !lines[0].trim()) {
        lines.shift();
      }
    }
    if (lines.length) {
      blocks.push({ text: lines.join("\n") });
    }
    lines = [];
  };

  text.split(/\r?\n/).forEach(line => {
    const numbered = NUMBERED.exec(line);
    const item = numbered ? numbered[2] : BULLET.exec(line)?.[1];
    if (!item) {
      lines.push(line);
      return;
    }
    // the text before the list ends without its last empty lines
    while (lines.length && !lines[lines.length - 1].trim()) {
      lines.pop();
    }
    endText();
    const last = blocks[blocks.length - 1];
    if (isList(last) && last.ordered === Boolean(numbered)) {
      last.items.push(item);
    } else {
      blocks.push({ ordered: Boolean(numbered), start: numbered ? Number(numbered[1]) : 1, items: [item] });
    }
  });
  endText();
  return blocks;
};

// the parts between ** are at the odd places
const withBold = (text: string): React.ReactNode => (BOLD.test(text)
  ? text.split(BOLD).map((part, index) => (index % 2 ? <strong key={index}>{part}</strong> : part))
  : text);

/**
 * The text of a reply, which the AI model formats a little although it is asked not to: **bold** and simple lists show
 * as such, and everything else as it is, also links and HTML.
 */
const AssistantReplyText = ({ text }: { text: string }) => {
  const { classes } = useStyles();

  return (
    <>
      {replyBlocks(text || "").map((block, index) => {
        if (!isList(block)) {
          return <React.Fragment key={index}>{withBold(block.text)}</React.Fragment>;
        }
        const items = block.items.map((item, itemIndex) => <li key={itemIndex}>{withBold(item)}</li>);
        return block.ordered
          ? <ol key={index} start={block.start} className={classes.list}>{items}</ol>
          : <ul key={index} className={classes.list}>{items}</ul>;
      })}
    </>
  );
};

export default AssistantReplyText;

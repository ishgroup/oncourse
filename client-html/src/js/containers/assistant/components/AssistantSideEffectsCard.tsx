/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useId } from 'react';
import { assistantAppearStyle } from '../utils/motion';
import {
  assistantCardStyle, assistantColors, assistantLabelStyle, assistantTitleStyle
} from '../utils/styles';
import AssistantSideEffectList from './AssistantSideEffectList';
import { formatAsOf } from './AssistantTableCard';

const useStyles = makeAppStyles()(theme => ({
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "stretch",
    ...assistantCardStyle(theme)
  },
  label: {
    ...assistantLabelStyle(theme),
    margin: 0
  },
  title: assistantTitleStyle,
  list: {
    margin: 0,
    paddingLeft: theme.spacing(2.5),
    fontSize: "0.8125rem",
    lineHeight: 1.5,
    overflowWrap: "anywhere"
  },
  footer: {
    fontSize: "0.75rem",
    color: assistantColors(theme).mutedText
  }
}));

interface Props {
  card: AssistantCard;
  className?: string;
}

/**
 * What else happens when the user does an action themselves, e.g. cancels a class: the automations that run, how many
 * students they may message and the website listing. onCourse works them out from the records as they are now, never
 * from the AI model's words, and shows the time they are as of. It changes nothing.
 */
const AssistantSideEffectsCard = ({ card, className }: Props) => {
  const { classes } = useStyles();
  const labelId = useId();

  const sideEffects = card.sideEffects || [];
  if (!sideEffects.length) {
    return null;
  }

  return (
    <section aria-labelledby={labelId} className={clsx(classes.card, className)}>
      <h3 id={labelId} className={classes.label}>{$t("assistant_side_effects")}</h3>
      {card.title && <p className={classes.title}>{card.title}</p>}
      <AssistantSideEffectList items={sideEffects} types={card.sideEffectTypes} className={classes.list} />
      {card.asOf && (
        <span className={classes.footer}>{$t("assistant_side_effects_as_of", [formatAsOf(card.asOf)])}</span>
      )}
    </section>
  );
};

export default AssistantSideEffectsCard;

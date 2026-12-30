/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantSideEffectType } from '@api/model';
import EventRoundedIcon from '@mui/icons-material/EventRounded';
import LanguageRoundedIcon from '@mui/icons-material/LanguageRounded';
import MailOutlineRoundedIcon from '@mui/icons-material/MailOutlineRounded';
import MeetingRoomRoundedIcon from '@mui/icons-material/MeetingRoomRounded';
import { makeAppStyles } from 'ish-ui';
import React from 'react';
import { assistantColors, assistantInlineIconStyle } from '../utils/styles';

const useStyles = makeAppStyles()(theme => ({
  // a side effect with an icon in place of its bullet: 📅 a date move, 🏫 the bookings kept, 🌐 a website listing,
  // ✉ a message to students
  sideEffectWithIcon: {
    display: "flex",
    alignItems: "flex-start",
    gap: theme.spacing(0.75),
    listStyle: "none",
    marginLeft: theme.spacing(-2.5)
  },
  sideEffectIcon: {
    ...assistantInlineIconStyle,
    color: assistantColors(theme).mutedText
  }
}));

// the icon of a side effect by its kind; other, or a kind a newer server sends, keeps the bullet
const SIDE_EFFECT_ICONS: Partial<Record<AssistantSideEffectType, typeof EventRoundedIcon>> = {
  "date_move": EventRoundedIcon,
  "booking_kept": MeetingRoomRoundedIcon,
  website: LanguageRoundedIcon,
  message: MailOutlineRoundedIcon
};

interface Props {
  items: string[];
  // the kind of each side effect, from a server that sends them
  types?: AssistantSideEffectType[];
  labelledBy?: string;
  className?: string;
}

/**
 * Side effects as the server worked them out, each with the icon of its kind, e.g. ✉ for a message to students.
 */
const AssistantSideEffectList = ({ items, types, labelledBy, className }: Props) => {
  const { classes } = useStyles();
  // the kinds count only when there is one for each side effect
  const kinds = types?.length === items.length ? types : [];

  return (
    <ul aria-labelledby={labelledBy} className={className}>
      {items.map((item, index) => {
        const Icon = SIDE_EFFECT_ICONS[kinds[index]];
        return Icon ? (
          <li key={index} className={classes.sideEffectWithIcon} data-side-effect-type={kinds[index]}>
            <Icon aria-hidden="true" className={classes.sideEffectIcon} />
            <span>{item}</span>
          </li>
        ) : (
          <li key={index}>{item}</li>
        );
      })}
    </ul>
  );
};

export default AssistantSideEffectList;

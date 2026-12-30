/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantCard } from '@api/model';
import $t from '@t';
import LockRoundedIcon from '@mui/icons-material/LockRounded';
import Button from '@mui/material/Button';
import { alpha } from '@mui/material/styles';
import TextareaAutosize from '@mui/material/TextareaAutosize';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useState } from 'react';
import { useStore } from 'react-redux';
import { isDirty, reset } from 'redux-form';
import { showConfirm } from '../../../common/actions';
import { LIST_EDIT_VIEW_FORM_NAME } from '../../../common/components/list-view/constants';
import { useAppDispatch, useAppSelector } from '../../../common/utils/hooks/redux';
import { State } from '../../../reducers/state';
import { cancelAssistantFilterCheck, checkAssistantFilter } from '../actions';
import { describeSearchError, isFilterCard, openFilteredList } from '../utils/filters';
import { stopWaitingForLink } from '../utils/links';
import { assistantAppearStyle } from '../utils/motion';
import {
  assistantButtonStyles,
  assistantCardStyle,
  assistantColors,
  assistantInlineIconStyle,
  assistantLabelStyle,
  assistantNoteStyle,
  assistantTitleStyle
} from '../utils/styles';

// the look follows the steps card: an outlined card with a label, the list's name and the explanation, then the search
const useStyles = makeAppStyles()(theme => ({
  ...assistantButtonStyles(theme),
  card: {
    ...assistantAppearStyle("bottom left"),
    alignSelf: "flex-start",
    ...assistantCardStyle(theme),
    width: "88%"
  },
  label: assistantLabelStyle(theme),
  title: assistantTitleStyle,
  explanation: {
    margin: 0,
    fontSize: "0.875rem",
    lineHeight: 1.5,
    overflowWrap: "anywhere"
  },
  count: {
    fontSize: "0.8125rem",
    color: assistantColors(theme).mutedText
  },
  search: {
    width: "100%",
    boxSizing: "border-box",
    // it grows with the search
    resize: "none",
    padding: theme.spacing(1),
    borderRadius: 8,
    border: `1px solid ${assistantColors(theme).inputBorder}`,
    fontFamily: "monospace",
    fontSize: "0.8125rem",
    lineHeight: 1.5,
    color: theme.palette.text.primary,
    backgroundColor: alpha(theme.palette.text.primary, 0.03),
    "&:focus-visible": {
      outline: `2px solid ${assistantColors(theme).accentLine}`,
      outlineOffset: 1
    }
  },
  note: {
    fontSize: "0.75rem",
    color: assistantColors(theme).mutedText
  },
  errors: {
    fontSize: "0.8125rem",
    color: assistantColors(theme).error,
    overflowWrap: "anywhere"
  },
  errorList: {
    margin: 0,
    paddingLeft: theme.spacing(2.5)
  },
  actions: {
    display: "flex",
    flexWrap: "wrap",
    gap: theme.spacing(1),
    marginTop: theme.spacing(0.5)
  },
  // the reassurance that nothing is saved, after a lock
  saveNote: assistantNoteStyle(theme),
  noteIcon: assistantInlineIconStyle
}));

interface Props {
  card: AssistantCard;
  // the card's key in the conversation, which the check of its edited search is kept by
  cardKey: string;
  className?: string;
  // a message can't be sent now
  disabled?: boolean;
  // sends the message asking the assistant to save the search as a filter; absent: the card doesn't offer it
  onSave?: (message: string) => void;
  // asks for the steps to search the list themselves; absent: the card doesn't offer it
  onShowMeHow?: () => void;
}

/**
 * A list search the onCourse Assistant offers under its reply: the AQL search the server validated, what it finds and
 * how many records it matched. "Apply to list" opens the list with the search, without saving anything. The user may
 * edit the search first: an edited search is checked again through /list/count, and an invalid one isn't applied.
 */
const AssistantFilterCard = ({
  card, cardKey, className, disabled = false, onSave, onShowMeHow
}: Props) => {
  const { classes } = useStyles();
  const dispatch = useAppDispatch();
  const store = useStore<State>();
  const check = useAppSelector(state => state.assistant.filterChecks[cardKey]);
  const [search, setSearch] = useState(card.search || "");

  if (!isFilterCard(card)) {
    return null;
  }

  const edited = search.trim() !== card.search.trim();
  // the check of the search the card holds now: a check of an earlier text doesn't tell about it
  const current = check?.search === search.trim() ? check : null;
  const checking = Boolean(current?.pending);
  const errors = !checking && current?.errors?.length ? current.errors : [];
  const searchId = `${cardKey}-search`;

  const onChange = (e: React.ChangeEvent<HTMLTextAreaElement>) => {
    const value = e.target.value;
    setSearch(value);
    // the search being checked is no longer the card's: its result mustn't open the list
    if (check?.pending && check.search !== value.trim()) {
      dispatch(cancelAssistantFilterCheck(cardKey));
    }
  };

  const apply = () => {
    // the search the server validated is applied as it is; an edited one only once it is checked again
    if (edited) {
      dispatch(checkAssistantFilter(cardKey, card.entity, card.route, search.trim()));
    } else {
      openFilteredList(card.route, card.search);
    }
  };

  const onApply = () => {
    // a link followed before stops waiting to open
    stopWaitingForLink();
    // the edit views of records don't guard leaving them: the user is asked first, as a link card asks
    if (isDirty(LIST_EDIT_VIEW_FORM_NAME)(store.getState())) {
      dispatch(showConfirm({
        cancelButtonText: "DISCARD CHANGES",
        onCancelCustom: () => {
          dispatch(reset(LIST_EDIT_VIEW_FORM_NAME));
          apply();
        },
        confirmButtonText: $t("cancel"),
        onConfirm: () => undefined
      }));
      return;
    }
    apply();
  };

  // the assistant proposes saving the search, as edited, on a review card, and validates it first: nothing is saved
  // until the user confirms that card. The entity and the search follow the message's text, so a translation can't
  // change them, and the assistant gets the list's entity as the card has it
  const onSaveClick = () => {
    onSave(`${$t("assistant_filter_save_message", [card.title])} (${card.entity}): ${search.trim()}`);
  };

  return (
    <section aria-label={card.title || $t("assistant_filter")} className={clsx(classes.card, className)}>
      <span className={classes.label}>{$t("assistant_filter")}</span>
      {card.title && <h3 className={classes.title}>{card.title}</h3>}
      {card.explanation && <p className={classes.explanation}>{card.explanation}</p>}
      {typeof card.count === "number" && (
        <span className={classes.count}>
          {card.count === 1 ? $t("assistant_filter_one_record") : $t("assistant_filter_records", [card.count])}
        </span>
      )}
      <label htmlFor={searchId} className={classes.note}>{$t("assistant_filter_search")}</label>
      <TextareaAutosize
        id={searchId}
        value={search}
        onChange={onChange}
        spellCheck={false}
        minRows={2}
        maxRows={6}
        className={classes.search}
        aria-invalid={errors.length > 0}
        aria-describedby={errors.length ? `${cardKey}-errors` : undefined}
      />
      {edited && <span className={classes.note}>{$t("assistant_filter_edited")}</span>}
      {errors.length > 0 && (
        <div id={`${cardKey}-errors`} role="alert" className={classes.errors}>
          {$t("assistant_filter_invalid")}
          <ul className={classes.errorList}>
            {errors.map((error, index) => (
              <li key={index}>{describeSearchError(error)}</li>
            ))}
          </ul>
        </div>
      )}
      <div className={classes.actions}>
        <Button
          size="small"
          variant="contained"
          color="primary"
          disableElevation
          disabled={checking || !search.trim()}
          onClick={onApply}
          className={classes.primaryButton}
        >
          {$t("assistant_filter_apply")}
        </Button>
        {card.canSave && onSave && (
          <Button
            size="small"
            variant="outlined"
            color="primary"
            disabled={disabled || checking || !search.trim() || errors.length > 0}
            onClick={onSaveClick}
            className={classes.secondaryButton}
          >
            {$t("assistant_filter_save")}
          </Button>
        )}
        {onShowMeHow && (
          <Button size="small" variant="outlined" color="primary" disabled={disabled} onClick={onShowMeHow} className={classes.secondaryButton}>
            {$t("assistant_show_me_how")}
          </Button>
        )}
      </div>
      <span className={classes.saveNote}>
        <LockRoundedIcon aria-hidden="true" className={classes.noteIcon} />
        {$t("assistant_filter_applies_without_saving")}
      </span>
    </section>
  );
};

export default AssistantFilterCard;

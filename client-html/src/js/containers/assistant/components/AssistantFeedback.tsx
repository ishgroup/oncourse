/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { AssistantFeedbackRating } from '@api/model';
import ThumbDownIcon from '@mui/icons-material/ThumbDown';
import ThumbDownOutlinedIcon from '@mui/icons-material/ThumbDownOutlined';
import ThumbUpIcon from '@mui/icons-material/ThumbUp';
import ThumbUpOutlinedIcon from '@mui/icons-material/ThumbUpOutlined';
import Button from '@mui/material/Button';
import IconButton from '@mui/material/IconButton';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import $t from '@t';
import clsx from 'clsx';
import { makeAppStyles } from 'ish-ui';
import React, { useState } from 'react';
import { useAppDispatch } from '../../../common/utils/hooks/redux';
import { sendAssistantFeedback } from '../actions';
import { ASSISTANT_MAX_FEEDBACK_COMMENT } from '../constants';
import { AssistantChatMessage } from '../model';
import { assistantButtonStyles, assistantColors, assistantInputStyle } from '../utils/styles';

const useStyles = makeAppStyles()(theme => ({
  ...assistantButtonStyles(theme),
  root: {
    alignSelf: "flex-start",
    display: "flex",
    flexDirection: "column",
    gap: theme.spacing(0.5),
    maxWidth: "88%",
    marginTop: theme.spacing(-1)
  },
  buttons: {
    display: "flex",
    alignItems: "center",
    gap: theme.spacing(0.25)
  },
  button: {
    color: assistantColors(theme).mutedText
  },
  note: {
    fontSize: "0.75rem",
    color: assistantColors(theme).mutedText
  },
  error: {
    color: assistantColors(theme).error
  },
  comment: {
    ...assistantInputStyle(theme),
    "& .MuiOutlinedInput-root": {
      borderRadius: 8,
      fontSize: "0.8125rem"
    }
  },
  commentButtons: {
    display: "flex",
    justifyContent: "flex-end",
    gap: theme.spacing(1)
  },
  commentButton: {
    height: 28
  }
}));

interface Props {
  message: AssistantChatMessage;
}

/**
 * Thumbs up or down under a reply of the assistant, then an optional comment. Rating again replaces the rating.
 */
const AssistantFeedback = ({ message }: Props) => {
  const { classes } = useStyles();
  const dispatch = useAppDispatch();

  // the comment is asked for after the user rated the reply in this panel
  const [commenting, setCommenting] = useState(false);
  const [comment, setComment] = useState("");
  const [thanked, setThanked] = useState(false);

  const rate = (rating: AssistantFeedbackRating) => {
    dispatch(sendAssistantFeedback(message.replyId, rating));
    setCommenting(true);
    setThanked(false);
  };

  // the comment is optional: the rating was saved when the user rated, so Send without a comment only closes the box
  const sendComment = () => {
    if (comment.trim()) {
      dispatch(sendAssistantFeedback(message.replyId, message.feedback, comment.trim()));
    }
    setCommenting(false);
    setThanked(true);
    setComment("");
  };

  const onCommentKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      sendComment();
    }
  };

  return (
    <div className={classes.root}>
      <div className={classes.buttons} role="group" aria-label={$t("assistant_rate_reply")}>
        <IconButton
          size="small"
          onClick={() => rate("up")}
          aria-label={$t("assistant_helpful")}
          aria-pressed={message.feedback === "up"}
          className={classes.button}
        >
          {message.feedback === "up" ? <ThumbUpIcon sx={{ fontSize: 16 }} /> : <ThumbUpOutlinedIcon sx={{ fontSize: 16 }} />}
        </IconButton>
        <IconButton
          size="small"
          onClick={() => rate("down")}
          aria-label={$t("assistant_not_helpful")}
          aria-pressed={message.feedback === "down"}
          className={classes.button}
        >
          {message.feedback === "down" ? <ThumbDownIcon sx={{ fontSize: 16 }} /> : <ThumbDownOutlinedIcon sx={{ fontSize: 16 }} />}
        </IconButton>
        {thanked && message.feedback && !message.feedbackError && (
          <Typography component="span" role="status" className={classes.note}>
            {$t("assistant_feedback_thanks")}
          </Typography>
        )}
      </div>

      {message.feedbackError && (
        <Typography role="alert" className={clsx(classes.note, classes.error)}>
          {message.feedbackError}
        </Typography>
      )}

      {commenting && message.feedback && !message.feedbackError && (
        <>
          <TextField
            value={comment}
            onChange={e => setComment(e.target.value)}
            onKeyDown={onCommentKeyDown}
            placeholder={$t("assistant_feedback_comment_placeholder")}
            slotProps={{
              htmlInput: { "aria-label": $t("assistant_feedback_comment"), maxLength: ASSISTANT_MAX_FEEDBACK_COMMENT }
            }}
            variant="outlined"
            size="small"
            className={classes.comment}
            multiline
            maxRows={4}
            fullWidth
            autoFocus
          />
          <div className={classes.commentButtons}>
            <Button
              size="small"
              variant="outlined"
              color="inherit"
              onClick={() => { setCommenting(false); setThanked(true); }}
              className={clsx(classes.tertiaryButton, classes.commentButton)}
            >
              {$t("skip")}
            </Button>
            <Button
              size="small"
              variant="contained"
              color="primary"
              disableElevation
              onClick={sendComment}
              aria-label={$t("assistant_feedback_send_comment")}
              className={clsx(classes.primaryButton, classes.commentButton)}
            >
              {$t("send")}
            </Button>
          </div>
        </>
      )}
    </div>
  );
};

export default AssistantFeedback;

/*
 * Copyright ish group pty ltd. All rights reserved. https://www.ish.com.au
 * No copying or use of this code is allowed without permission in writing from ish.
 */

import { decomposeColor } from "@mui/material/styles";
import { currentTheme } from "ish-ui";
import {
  assistantButtonStyles,
  assistantChipStyle,
  assistantColors,
  assistantInputStyle,
  assistantLabelStyle,
  assistantLinkStyle,
  assistantNoteStyle,
  assistantSuccessStyle,
  assistantWarningStyle
} from "../../js/containers/assistant/utils/styles";

const THEMES = ["default", "dark", "monochrome", "highcontrast"] as const;

// WCAG 2.1 AA
const TEXT = 4.5;
const BOUNDARY = 3;

type Rgb = number[];

/**
 * @return the colour as it shows over the background, which is opaque
 */
const over = (color: string, background: Rgb): Rgb => {
  const { values } = decomposeColor(color);
  const opacity = (values as number[])[3] ?? 1;
  return background.map((channel, i) => values[i] * opacity + channel * (1 - opacity));
};

const luminance = (rgb: Rgb) => {
  const [r, g, b] = rgb.map(channel => {
    const value = channel / 255;
    return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
};

const contrast = (color: string, background: Rgb) => {
  const [lighter, darker] = [luminance(over(color, background)), luminance(background)].sort((a, b) => b - a);
  return (lighter + 0.05) / (darker + 0.05);
};

const borderColor = (border: string) => border.replace("1px solid ", "");

describe("Contrast of the onCourse Assistant's colours", () => {
  THEMES.forEach(name => {
    describe(`in the ${name} theme`, () => {
      const theme = currentTheme(name);
      const { palette } = theme;
      const colors = assistantColors(theme);
      const buttons = assistantButtonStyles(theme);
      const input = assistantInputStyle(theme);

      const paper = over(palette.background.paper, [255, 255, 255]);
      const page = over(palette.background.default, [255, 255, 255]);
      const on = (color: string) => over(color, paper);

      // what the assistant's text is shown on: the panel, its reply bubbles and cards, and the callouts in them
      const surfaces: Record<string, Rgb> = {
        panel: paper,
        bubble: on(colors.bubble),
        proposal: on(colors.proposal),
        "warning in a card": over(colors.warning, on(colors.bubble)),
        "note in a card": over(colors.note, on(colors.bubble)),
        "note in a proposal": over(colors.note, on(colors.proposal))
      };

      // the default theme has the colours of the SST-260 mock, by the product's choice also where they are too light
      const designed = name === "default"
        ? [colors.accentContrast, colors.accentText, colors.accentLine, colors.success]
        : [];

      const expectContrast = (pairs: Record<string, [string, Rgb]>, atLeast: number) => {
        const tooLow = Object.entries(pairs)
          .filter(([, [color]]) => !designed.includes(color))
          .map(([pair, [color, background]]) => [pair, Math.round(contrast(color, background) * 100) / 100])
          .filter(([, ratio]) => ratio < atLeast);
        expect(tooLow).toEqual([]);
      };

      test("text can be read on every surface", () => {
        const texts = {
          text: palette.text.primary,
          note: assistantNoteStyle(theme).color,
          warning: assistantWarningStyle(theme).color
        };
        const cardTexts = {
          label: assistantLabelStyle(theme).color,
          link: assistantLinkStyle(theme).color,
          success: assistantSuccessStyle(theme).color,
          error: colors.error,
          placeholder: input["&&& .MuiInputBase-input::placeholder"].color
        };
        const pairs: Record<string, [string, Rgb]> = {};
        Object.entries(surfaces).forEach(([surface, background]) => {
          Object.entries({ ...texts, ...(surface.startsWith("note") ? {} : cardTexts) }).forEach(([text, color]) => {
            pairs[`${text} on ${surface}`] = [color, background];
          });
        });
        expect(input["&&& .MuiInputBase-input::placeholder"].opacity).toBe(1);
        expectContrast(pairs, TEXT);
      });

      test("buttons, chips and the user's messages can be read, also under the pointer", () => {
        const { primaryButton, secondaryButton, tertiaryButton } = buttons;
        const chip = assistantChipStyle(theme);
        const pairs: Record<string, [string, Rgb]> = {
          "user's message": [colors.accentContrast, on(colors.accent)],
          "Guidance only or the floating button under the pointer": [colors.accentContrast, on(colors.accentHover)],
          "primary button": [primaryButton.color, on(primaryButton.backgroundColor)],
          "primary button, hover": [primaryButton.color, on(primaryButton["&:hover"].backgroundColor)],
          "secondary button": [secondaryButton.color, on(secondaryButton.backgroundColor)],
          "tertiary button": [tertiaryButton.color, on(tertiaryButton.backgroundColor)],
          chip: [chip.color, on(chip.backgroundColor)]
        };
        // a note has no buttons
        Object.entries(surfaces).filter(([surface]) => !surface.startsWith("note")).forEach(([surface, background]) => {
          pairs[`secondary button on ${surface}, hover`] = [
            secondaryButton.color, over(secondaryButton["&:hover"].backgroundColor, background)
          ];
        });
        expectContrast(pairs, TEXT);
      });

      if (name === "default") {
        test("the colours are those of the design", () => {
          expect(colors).toEqual(expect.objectContaining({
            accent: "#f7941d",
            accentContrast: "#fff",
            accentText: "#d97706",
            accentLine: "#f7941d",
            success: "#16a34a"
          }));
          expect(buttons.primaryButton.color).toBe("#fff");
        });
      }

      test("the hint of prefilled fields can be read on a screen and in its mark", () => {
        const mark = (background: Rgb) => over(colors.prefilled, background);
        expectContrast({
          "on paper": [colors.accentText, paper],
          "on the page": [colors.accentText, page],
          "in a mark on paper": [colors.accentText, mark(paper)],
          "in a mark on the page": [colors.accentText, mark(page)]
        }, TEXT);
      });

      test("text boxes, outlined buttons and focus outlines can be seen", () => {
        const pairs: Record<string, [string, Rgb]> = {
          "text box": [input["&& .MuiOutlinedInput-notchedOutline"].borderColor, paper],
          "text box, focused": [input["&& .Mui-focused .MuiOutlinedInput-notchedOutline"].borderColor, paper]
        };
        ["panel", "bubble", "proposal"].forEach(surface => {
          pairs[`secondary button on ${surface}`] = [borderColor(buttons.secondaryButton.border), surfaces[surface]];
          pairs[`focus outline on ${surface}`] = [colors.accentLine, surfaces[surface]];
          pairs[`text box on ${surface}`] = [colors.inputBorder, surfaces[surface]];
        });
        expectContrast(pairs, BOUNDARY);
      });
    });
  });
});

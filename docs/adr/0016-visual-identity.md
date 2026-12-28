# 16. Visual identity: "prato feito"

- Date: 2026-12-27
- Status: Accepted

## Context

ADR-0014 gave every page a mobile-first layout on Pico CSS, with Pico's own
colours and the system font. It reads well but looks like any other page made
with Pico. Customers will use the app often, and it should look like the food
business it serves.

Three directions were drawn over the real screens: a credit notebook (blue
ink, red margin), a street-market poster (yellow and red, huge prices) and a
"prato feito" (the colours of a home-cooked plate).

## Decision

- **"Prato feito".** Kale green for the header and links, roast orange for the
  main action of each page, bean brown and rice white in the illustration. The
  mark is the name in Gabarito, and a small plate as the browser icon.
- **One illustration**, `img/plate.svg`: rice, beans, kale and a roast
  drumstick, on the login page and the customer's home. It is decoration, not
  the day's menu, so its alternative text is empty.
- **Pico stays.** The palette is set through Pico's variables and a few of our
  own at the top of `acerto.css`, for light and dark mode. No build step.
- **Fonts served from this origin**: Gabarito for titles and amounts, Figtree
  for text. Both are variable fonts under the SIL Open Font License, Latin
  subset, about 54 KB together, with the licenses next to the files. The
  content security policy does not change; `/fonts/**` and `/img/**` need no
  login, like the stylesheets, because the login page uses them.
- **Colour never carries meaning alone.** An order's state is written out, and
  the colour repeats it. Button text is dark, because white on this orange is
  too faint; checked boxes are green for the same reason.
- **JavaScript where it makes a form easier**, in one file of this origin,
  `js/acerto.js`: options that exclude each other, fields that matter for only
  one answer, the options of the chosen dish, rows added to a list, dialogs, a
  copy button and the account menu. Pages opt in with `data-` attributes. The rules
  stay on the server, which validates every form again.
- **A few classes** (such as `hero`, `balance`, `links`, `size` and `tag`) join
  the two of ADR-0014, where one element needs more than one look.

## Alternatives considered

1. **The notebook.** The closest to the name and to the accounts, but it says
   more about debt than about food.
2. **The market poster.** The most striking, but tiring for the admin's daily
   use, and it shouts what a customer owes.
3. **Fonts from Google Fonts.** No files in the repository, but a third-party
   request on every page and a wider content security policy.

## Consequences

Positive:

- The app has a look of its own, and changing a colour is one line per theme.
- Pages still make no third-party requests.

Negative:

- About 60 KB more on the first visit; text shows in the system font until the
  fonts arrive.
- Letters outside the Latin subset fall back to the system font.
- The stylesheet is larger and depends on more of Pico's variables, so an
  update of Pico needs a look at the pages.

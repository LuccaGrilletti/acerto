# 14. Mobile-first layout with Pico CSS, served from this origin

- Date: 2026-12-21
- Status: Accepted. Colours, fonts and more classes added by [ADR-0016](0016-visual-identity.md)

## Context

The screens were plain Thymeleaf HTML with no stylesheet and no viewport tag.
Customers will use the app on their phones, where wide tables pushed actions
such as "Retirei" and "Cancelar" off screen. The content security policy
(ADR-0003) allows resources from this origin only, with no inline styles or
scripts. The backend is the focus of the project, so styling should take
little code and stay out of the business rules.

## Decision

- **Pico CSS, classless build** (v2.1.1), styles semantic HTML as it is:
  headers, navigation, articles as cards, forms and tables. A small
  `acerto.css` adds the few rules the pages need, tied to elements, ARIA roles
  and two classes (`outline` for secondary actions, `link` for a button that
  reads as a link).
- **Served from this origin.** The file is vendored in
  `static/css/vendor/`, with its MIT license next to it. No CDN: the policy
  stays `'self'`, pages make no third-party requests, and the version is pinned
  in the repository.
- **The policy allows `data:` images** (`img-src 'self' data:`), which Pico
  uses for icons such as the select arrow and the checkbox mark. Images cannot
  run code; scripts and styles stay limited to this origin. Stylesheets and
  scripts (`/css/**`, `/js/**`) need no login, so the login page is styled.
- **Shared Thymeleaf fragments** (`fragments/layout.html`) hold the head, the
  customer navigation, the footer and the flash messages. No Layout Dialect:
  parameterized fragments are enough and add no dependency.
- **Mobile first.** Pages are checked at 390 px wide, light and dark mode.
  Lists with actions are cards, one per item, with the actions in view;
  tables are kept for amounts and scroll sideways when too wide. The customer
  area and the login pages use the layout now; the admin screens follow.

## Alternatives considered

1. **Bootstrap.** Complete, but every element needs classes, and the pages
   would carry much more markup for the same result.
2. **Tailwind.** Needs a build step with Node in a Maven project, for screens
   that are intentionally simple.
3. **A CDN link.** No file in the repository, but a third-party request on
   every page, a wider content security policy, and the need for subresource
   integrity to trust the file.
4. **Hand-written CSS only.** No dependency, but forms, cards and dark mode
   would take far more CSS to look right.

## Consequences

Positive:

- Styles live in two files; markup stays semantic and readable in tests.
- Dark mode follows the phone's setting with no extra work.

Negative:

- Updating Pico means replacing the vendored file by hand.
- The classless build limits customization to Pico's variables and a few rules.
- The quantity field uses the `:has()` selector (Chrome 105+, Safari 15.4+);
  older browsers show it stacked under its label, still usable.
- Stylesheets are not versioned by content yet: after a deploy, browsers may
  keep an old copy for a while. Content-hash URLs
  (`spring.web.resources.chain.strategy.content`) belong to the deployment step.

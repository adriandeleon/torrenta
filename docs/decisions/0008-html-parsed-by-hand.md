# 8. Search definitions parse HTML with a small parser of Torrenta's own

## Context

A search definition ([its format](https://torrenta-project.dev/docs/search-definitions/)) reads a site's results page with CSS selectors.
jsoup does that well, but it is another dependency in the image and in the module path, for a
narrow use: a page fetched, a few selectors, a few attributes.

## Decision

`search.HtmlParser` is a lenient parser for what results pages contain, and `Selector` the small
CSS subset a listing needs: tag, class, id and attribute tests, the `nth-`, `first-` and `last-`
`child` and `of-type` pseudo-classes and `:contains`, joined by the descendant and child
combinators; no lists, siblings or `:not`. Ancestors are looked for no higher than the element a
selector is asked of, as jsoup does, so a definition written against jsoup reads the same. JSON answers go
through `JsonExtractor` with JSON-pointer paths.

## Consequences

- No new dependency; the parser is tested against the shipped examples' recorded pages.
- A selector outside the subset is refused with the key at fault (`DefinitionException`), rather
  than half-working.
- Malformed HTML is read the way this parser reads it, which can differ from a browser in corners.

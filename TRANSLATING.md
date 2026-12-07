# Translating Waypointer

The canonical catalog is
[`src/main/resources/assets/waypointer/lang/en_us.json`](src/main/resources/assets/waypointer/lang/en_us.json).
It is the only language file inside the mod jar. Every other language lives in
[`translations/lang`](translations/lang) and is downloaded by the mod at runtime.

## How translations reach players

- A release build writes `assets/waypointer/i18n/remote-locales.json` into the jar. It pins the release commit and
  the SHA-256 and byte count of every file in `translations/lang` at that commit.
- When a player selects a language other than English, the mod downloads that one file from
  `raw.githubusercontent.com/ethanrjs/waypointer/<release commit>/translations/lang/<locale>.json`, checks it against
  the manifest and the English catalog, caches it under `config/waypointer/languages/`, and reloads resources.
  Anything that fails a check is ignored and English stays active.
- Because the commit is pinned, a translation merged today shows up for players with the next release, not before.
- Development builds without `-PtranslationCommit=<sha>` ship a disabled manifest and only show English.

## Adding or changing text

- Put user-facing copy in `en_us.json`, then render it with `Component.translatable("waypointer.<area>.<name>")`.
- Keys are dotted and start with `waypointer.`. Segments are lowercase with underscores, except where a key embeds a
  stable id that is camelCase in the code, such as a setting id (`waypointer.settings.setting.boxStyle.label`).
- Keep serialized ids, command syntax, file-format tokens, and user-provided route or waypoint names unchanged.
- Pass dynamic values as component arguments instead of concatenating them:
  `Component.translatable("waypointer.route.progress", current, total)`.
- English values number their arguments: `%1$s`, `%2$s`. Only `s` conversions are allowed (no `%d` or `%f`);
  write `%%` for a literal percent sign. A bare `%s` counts left to right, so `%s` and `%1$s` are the same argument.
- Counted nouns (`waypointer.count.<noun>`, see `Counts`) have one key per plural category. English has
  `<key>.one` and `<key>.many`, where `.many` means "not one".

Settings keys are derived from the setting catalog ids:

- `waypointer.settings.category.<category-id>`
- `waypointer.settings.group.<category-id>.<group-id>`
- `waypointer.settings.setting.<setting-id>.label`
- optional `.tooltip`, `.color_picker_title`, and `.color_swatch_tooltip`
- `waypointer.settings.setting.<setting-id>.option.<option-id>` for choices, where `<option-id>` is the lowercase
  option name (`outlined`, `filled_outlined`). Older `.option.<index>` keys (`.option.0`) are no longer read;
  translate the named keys.

To list the English strings that changed since a release, diff the catalog against its tag:

```powershell
git diff v1.15.1 -- src/main/resources/assets/waypointer/lang/en_us.json
```

### Plural categories

A locale file may give a counted noun any of the CLDR categories `.zero`, `.one`, `.two`, `.few`, `.many` and
`.other`. `PluralRules` picks the category for the count and the selected language (for example Russian 2 is
`.few`, 5 is `.many`; Welsh 0 is `.zero`, 2 is `.two`), then uses the first of these keys the language has:

1. the count's own category, such as `waypointer.count.route.few`;
2. `.other`;
3. the older pair: `.one` for exactly 1, `.many` for any other count.

So a file with only `.one` and `.many` keeps working, and a language with more forms adds the categories it
needs. Every category key takes the same argument as the English `.many` value. Languages without plural forms
(Japanese, Chinese, Korean and others) always select `.other`; French and Brazilian Portuguese count 0 as `.one`.

## Adding a locale

Use an exact Minecraft locale filename such as `de_de.json` and keep the file UTF-8 without a byte-order mark.
Locale files are sparse overlays: add only keys that have a translation. Do not copy a value that is identical to
`en_us`; omit that key and the English text is used. An empty `{}` catalog is valid.

Each included key must exist in `en_us.json`, have a nonblank string value, and use the same argument numbers as
the English value (the order may change). Duplicate keys are rejected. The mod applies the same checks to a
downloaded file and refuses the whole file if any key fails.

### Regional locales

A regional variant builds on its language's main locale: the mod loads the main locale's file first and the
regional file on top of it, so the regional file only needs the strings that differ.

| Regional locales | Build on |
| --- | --- |
| `de_*` (`de_at`, `de_ch`) | `de_de` |
| `es_*` (`es_ar`, `es_cl`, `es_ec`, `es_mx`, `es_uy`, `es_ve`) | `es_es` |
| `fr_*` (`fr_ca`, `fr_ch`) | `fr_fr` |
| `nl_*` (`nl_be`) | `nl_nl` |

English variants (`en_gb`, `en_au`, ...) build on the bundled `en_us` like every language, so they only need keys
whose British, Australian or Canadian spelling differs. `pt_br` and `pt_pt` stay separate, and so do languages
whose code only looks regional (`ast_es`, `esan`). A key the regional file leaves out shows the main locale's text,
and a key neither file has shows English.

Keep all Mojang locale files in `translations/lang` so the remote manifest has stable locale coverage. A locale can
remain `{}` until translations arrive.

Run the catalog checks before submitting:

```powershell
./gradlew.bat test --tests com.babbur.waypointer.i18n.TranslationCatalogTest
```

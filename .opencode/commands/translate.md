---
description: Complete missing translations and validate placeholders
---

Complete translations for $ARGUMENTS (for example `fr`, `de`, `values-fr`, or a key prefix). If
no locale is given, default to the remaining missing French keys from issue #9 and report the
status of other locales.

1. Read the English source `composeApp/src/commonMain/composeResources/values/strings.xml`.
2. Fill keys in the matching `values-<locale>/strings.xml`; reuse existing Android translations
   where the key and meaning match. Do not rename/remove existing keys.
3. Preserve placeholders (`%1$s`, `%d`, plurals `one`/`other`) and XML escaping exactly. Check
   the placeholder parity reported by the preflight.
4. Run `python3 scripts/ios_preflight.py --require-complete <locale>` for every locale you
   completed and fix all errors.
5. Report keys added and any keys left for later; commit only the translation files and any docs
   update requested by the user.

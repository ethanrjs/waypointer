# Release notes

Every release tag needs handwritten notes. Commit them at `release-notes/<tag>.md`,
or put them in the annotated tag after the subject and a blank line.

When the notes are in a file, commit it with the release changes before pushing the tag.

```shell
git tag -a v1.8.5 -m "Release v1.8.5"
git push origin main
git push origin v1.8.5
```

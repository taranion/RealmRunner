# Realm Runner website

Built with [Hugo](https://gohugo.io/) 0.173 or newer. No theme and no npm.

```bash
cd website
hugo server -D      # preview on http://localhost:1313/RealmRunner/, with drafts
```

A push to `master` that touches `website/` puts the site online (`.github/workflows/website.yml`).

## Add an article

```bash
hugo new content players/my-article.md
hugo new content admins/standards/gmcp.md
```

Then write Markdown below the header and set these fields:

| Field | Use |
| --- | --- |
| `title` | The headline |
| `linkTitle` | A shorter name for menus, if needed |
| `description` | The large first paragraph, also used in lists and by search engines |
| `weight` | Position in the menu, small numbers first |
| `draft` | Remove it, or set it to `false`, to publish |

Side menu, overview pages and "Back" / "Next" follow from the folders. A new
topic is a new folder with an `_index.md`, such as `content/admins/standards/`.

Link to other articles with `[text]({{< relref "maps" >}})`. The build fails if the target is missing.

## Screenshots

Put the PNG into `assets/img/screens/` and write in the article:

```
{{< screenshot src="steam-arcana" crop="18 101 344 344" alt="What can be seen" caption="Text below" >}}
```

`crop` is optional and means x, y, width and height in a window 1500 pixels wide.
A picture taken at double size works with the same numbers. To replace a
picture, overwrite the file. `trigger-editor.png` is already cut by hand, because
the whole window shows a server and an account name.

## Languages

English is the main language, German lies under `/de/`. A translation is a file
beside the original with `.de` in its name:

```
content/players/maps.md       ->  /players/maps/
content/players/maps.de.md    ->  /de/players/maps/
```

An article without a German file is missing from the German menus. The language
link then leads to the overview above it. To link from a German article to one
that exists in English only, write `{{< relref path="maps" lang="en" >}}`.

Buttons, menu names and other texts of the templates are in `i18n/en.yaml` and
`i18n/de.yaml`. A further language needs a block in `hugo.toml` and a file there.

## Download page

The build reads the GitHub releases and matches the file names against
`data/packages.yaml`. When a package is renamed or added, change it there. The
newest full release counts, and only if there is none, the newest preview.

# Documentation

This directory contains the engineering documentation for LocalInterp. The project README is the entry point for installation and first use; the documents below cover build tasks, product requirements, system design and reference material.

The structure follows four documentation types:

- **Getting started** and task instructions: how to install, build, test and operate the app.
- **Reference**: exact requirements, model inventory, interface specification and licenses.
- **Explanation**: how the system works and why the main design choices were made.

## Document map

| Document | Type | Audience | Contents |
|---|---|---|---|
| [../README.md](../README.md) | Overview and quick start | Users | Features, screenshots, download, first use, repository layout |
| [requirements.md](requirements.md) | Reference | Product and engineering | Scope, FR-01 to FR-15, non-functional requirements, implementation map, constraints |
| [architecture.md](architecture.md) | Explanation | Engineering | Data flow, language arbitration, half-duplex and barge-in, push-to-talk, translation, synthesis, model storage, threads |
| [ui.md](ui.md) | Reference | Design and engineering | Screen layout, interaction states, visual tokens, accessibility labels |
| [models.md](models.md) | Reference | Engineering | Bundled models, sizes, sources, conversion, routing, decoding, quality results |
| [build.md](build.md) | Task guide | Engineering | Prerequisites, third-party fetch, model preparation, native build, APK signing, release packaging |
| [testing.md](testing.md) | Task guide and reference | Engineering and QA | Test layers, commands, cases, quality and performance results, gaps |
| [licenses.md](licenses.md) | Reference | Legal and compliance | MIT project license, third-party models, voices, runtimes and attribution |

## Conventions

- Documents describe the behavior of the current release. Change history belongs in git commits and release notes, not in these files.
- Commands assume the repository root as the working directory.
- File and class names refer to the current source tree. Model paths are relative to `models/` unless stated otherwise.
- Measurements state the environment and method used to obtain them.
- Public documentation does not include local deployment configuration, private network addresses or internal working notes.
- License and attribution details are kept in [licenses.md](licenses.md), with license texts under [`../licenses/`](../licenses/).

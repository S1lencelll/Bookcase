# Code signing policy

This policy covers the **StarReader** (星阅) Windows x64 installer and project executables in [S1lencelll/Bookcase](https://github.com/S1lencelll/Bookcase). Mobile packages use their own platform signing mechanisms.

## Current status

The initial Windows preview uses a locally self-signed certificate for integrity checks. Windows may show an unknown publisher. The installer does not install a trusted root or change security settings. Verify the file hash against its GitHub release. Report unexpected differences through [the issue tracker](https://github.com/S1lencelll/Bookcase/issues) without posting private information.

We are seeking admission to the SignPath Foundation program. No preview is represented as Foundation-signed unless that specific release says so and its signature verifies. The following attribution applies only to future releases approved and signed through the program.

> Free code signing provided by [SignPath.io](https://about.signpath.io/), certificate by [SignPath Foundation](https://signpath.org/)

## Team and review

| Responsibility | Member |
| --- | --- |
| Author and committer | [S1lencelll](https://github.com/S1lencelll) |
| Reviewer | [S1lencelll](https://github.com/S1lencelll) |
| Release approver | [S1lencelll](https://github.com/S1lencelll) |

This is an individually maintained project. The maintainer reviews contributions, including workflow and packaging changes, before inclusion. Repository and signing access require multi-factor authentication. Each public signing request requires an explicit decision by the approver after reviewing the commit, build origin, test results, product metadata and intended release. A successful build alone does not authorize signing or publishing.

## Build and scope

The [Windows workflow](../.github/workflows/windows.yml) builds an unsigned MSI from the checked-out commit and runs the desktop checks. It has read-only repository access. Only the project's own outputs may be submitted for signing. Product name and version must match StarReader and the release version in [mobile-version.xcconfig](../mobile-version.xcconfig). Third-party libraries and the bundled open-source Java runtime retain their upstream identities and are not submitted for re-signing.

## Privacy policy

The [Windows privacy policy](PRIVACY.txt) describes offline operation, optional network access, service providers, local storage and deletion. It is included in the installer and available in the application under 我的与设置 → 联网与隐私.

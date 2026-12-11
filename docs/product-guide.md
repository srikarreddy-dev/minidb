# MiniDB — product guide and edition specification

**Public engineering preview; no paid edition is available.** Product focus: Offline inspection of committed relational page frames. Community and the merged preview are implemented; other tier descriptions are proposed requirements.

## Setup and first workflow

Java 17+ and Make. `make test` compiles and runs both test suites.

Call `dev.srikar.minidb.StorageInspection.inspect(Path.of("build/inventory.db"))` from a Java application using the compiled classes, with the database closed. Inspect frame count, committed bytes, payload bytes and trailing bytes. A truncated tail is reported without mutation; invalid complete frames fail with IOException. Maximum inspected file size is 1 GiB. Use a synthetic database created by `make sql` first.

## Verification and troubleshooting

- Run the README verification commands on the checked-out revision.
- [Post-merge CI evidence](https://github.com/srikarreddy-dev/minidb/actions/runs/48640393137) is historical, not a warranty.
- Reproduce with synthetic inputs. Record commit, environment, configuration and sanitized errors in bug reports. Do not upload secrets or confidential data.
- If a report is incomplete or fails, investigate rather than assuming a safe or correct result.

## Edition specification

| Edition | Scope | Release requirement |
|---|---|---|
| Community | Existing documented core | Available; version and limitations in README |
| Pro | Read-only page-frame inspection and versioned JSON CLI; storage analysis and recovery guidance | Preview available; remaining features require documented API, positive and negative tests, clean-install verification and versioned outputs |
| Team | Shared review reports and approved maintenance runbooks | Planned; demonstrate scope isolation, authorized collaboration, configuration history and conflict handling |
| Enterprise | Authenticated service boundary, backup/restore verification, change records and durability review | Planned; threat model, least privilege, recovery/retention tests, independent review and support terms |
| Commercial/OEM | Support, integration and separately negotiated add-ons | Not offered; ownership, dependency and written agreement review required |

## Security and operational boundaries

Educational single-process relational engine; CRC32 is not cryptographic integrity; no distributed SQL or live production inspection. No service-level agreement, hosted service or compliance certification is promised. Use only supported, trusted inputs.

## Licensing and distribution

Existing MIT grants remain unchanged. Publicly released preview code is not proprietary or paywalled. Future paid offerings may provide support, managed services or separately developed add-ons only after rights and dependency review. This guide sets no commercial terms, pricing, or entitlement service.

## Release checklist

- [ ] Complete remaining Pro functionality with end-to-end tests.
- [ ] Complete Team and Enterprise isolation, governance and audit controls.
- [ ] Confirm ownership and notices; obtain approval of commercial terms.
- [ ] Publish versioned artifacts, user/administrator guides and upgrade/rollback notes.
- [ ] Independently review and document support/security contact arrangements.

## Integrity CLI preview

After `make compile`, run `java -cp build/classes dev.srikar.minidb.InspectCli build/inventory.db --require-clean` on a closed relational page-store database. JSON fields are schema_version, frames, committed_bytes, payload_bytes and trailing_bytes. Exit 0 means the report succeeded, 3 means trailing bytes violate the optional clean-tail gate, and 2 means invalid input, busy or unreadable storage, or frame corruption. Without the gate, trailing bytes are reported rather than rejected. This CLI never opens the write/recovery path.

## Versioned review policy (local collaboration preview)

Call `StorageInspection.review(path, new StorageInspection.Policy(1, "review", 2, 0, 1, 1048576))` for a typed, versioned policy covering maximum trailing bytes, minimum committed frames and maximum committed bytes. The result contains the policy and snapshot with stable findings. Invalid files still fail closed; no truncation or recovery is performed. Profiles are Java records for trusted local callers, not a hosted registry or a new CLI file format.

## Audit evidence preview

Call `StorageInspection.evidence(path, policy)`. The digest binds inspection counts, policy and result, not database contents. Different files with identical counts can match. Inspection remains read-only and corruption still fails. Length-prefixed UTF-8 fields are hashed; retain the digest independently. Not signed or immutable logging.

## Release source inventory

Run `python3 tools/release_inventory.py > /tmp/source-inventory.json` from a clean repository root and `python3 tools/release_inventory.py --verify /tmp/source-inventory.json` against the same revision. CI tests the inventory tool and archives a bounded, deterministic manifest of tracked regular files, Git blob IDs and SHA-256 hashes of checkout bytes. Dirty tracked files and unsupported file types fail closed; untracked files are intentionally excluded. This requires a trusted checkout with no concurrent writer, and line-ending conversion can change hashes. It is a source inventory, not a dependency SBOM, signed provenance, reproducible binary build or security certification. Retain the manifest independently.

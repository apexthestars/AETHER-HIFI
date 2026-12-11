# dr_flac

Single-file FLAC decoder by David Reid, from https://github.com/mackron/dr_libs (file `dr_flac.h`).

- License: public domain (Unlicense) or MIT No Attribution, your choice; the text is at the end of `dr_flac.h`.
- Version: the header calls itself v0.13.5 and was taken from the `master` branch on 2026-12-08. A commit hash could not be
  looked up at that moment, so the exact content is pinned by checksum instead.
- SHA-256 of `dr_flac.h`: `bd569c910a7c465e481fd50af84e2871e81e2154e30ac510d98f953cc0d5a546`
- Compiled with `DR_FLAC_NO_STDIO` and `DR_FLAC_NO_OGG` (only the callback API is used; Ogg-FLAC is not needed).
- Not modified. To update: replace the file, run `bash tools/run-native-tests.sh`, update the checksum here.

#!/usr/bin/env bash
# Regenerate Marketplace screenshots, the demo video and README GIFs from the invented demo
# (docs/demo/make_demo.py). Opens a sandbox IDE for about a minute: do not click into it.
# Output: docs/media/marketplace/*.png (2x), docs/media/marketplace/session-compass-demo.mp4,
# docs/media/*.gif. Needs ffmpeg.
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "${repo_root}"
if [[ -z "${JAVA_HOME:-}" ]]; then
  for jbr in /Applications/PyCharm*.app/Contents/jbr/Contents/Home; do
    [[ -x "${jbr}/bin/java" ]] && export JAVA_HOME="${jbr}" && break
  done
fi
./gradlew runIde -Pdemo --console=plain
capture=build/demo-capture
media=docs/media
mkdir -p "${media}/marketplace"
cp "${capture}"/[1-9]-*.png "${media}/marketplace/"
ffmpeg -loglevel error -y -framerate 8 -i "${capture}/frames/%05d.png" \
  -c:v libx264 -pix_fmt yuv420p -crf 20 -r 30 -movflags +faststart "${media}/marketplace/session-compass-demo.mp4"

# Scene start frames, as logged by DemoCaptureActivity ("shot <name> frame=<n>").
frame() { sed -n "s/^shot $1 frame=//p" "${capture}/capture.log"; }
gif() { # name, first frame, frame after the last
  ffmpeg -loglevel error -y -framerate 10 -start_number "$2" -i "${capture}/frames/%05d.png" -frames:v $(( $3 - $2 )) \
    -vf "fps=10,scale=960:-1:flags=lanczos,split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4" \
    "${media}/$1.gif"
}
gif find-by-ticket "$(frame 1-overview)" "$(frame 3-group-by-ticket)"
gif group-by-ticket-and-day "$(frame 3-group-by-ticket)" "$(frame 5-color-legend)"
gif legend-and-file-sessions "$(frame 5-color-legend)" "$(frame 7-settings)"
echo "media written to ${media}"

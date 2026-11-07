#!/usr/bin/env python3
"""Generate a large XMLTV sample for host-side checks.

Usage:
    python fixtures/gen_large.py fixtures/large.xml
    python fixtures/gen_large.py fixtures/large.xml --channels 1000 --programmes 300

The output is intentionally not committed; the script is the fixture.
"""

import argparse
import datetime


def stamp(value: datetime.datetime) -> str:
    return value.strftime("%Y%m%d%H%M%S")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", help="path of the XMLTV file to write")
    parser.add_argument("--channels", type=int, default=500)
    parser.add_argument("--programmes", type=int, default=200)
    args = parser.parse_args()

    base = datetime.datetime(2024, 1, 1, 0, 0, 0)
    with open(args.output, "w", encoding="utf-8", newline="\n") as handle:
        handle.write('<?xml version="1.0" encoding="UTF-8"?>\n<tv>\n')
        for channel in range(args.channels):
            handle.write(
                f'  <channel id="ch{channel}">'
                f"<display-name>Channel {channel}</display-name>"
            )
            if channel % 10 == 0:
                handle.write(f'<logo src="http://logo/{channel}.png"/>')
            handle.write("</channel>\n")

        for channel in range(args.channels):
            start = base
            for index in range(args.programmes):
                end = start + datetime.timedelta(minutes=30)
                handle.write(
                    f'  <programme channel="ch{channel}" '
                    f'start="{stamp(start)} +0800" stop="{stamp(end)} +0800">\n'
                )
                handle.write(f'    <title lang="zh">节目 {channel}-{index}</title>\n')
                handle.write(
                    f'    <title lang="en">Programme {channel}-{index}</title>\n'
                )
                if index % 3 == 0:
                    handle.write(f'    <desc lang="zh">简介 {channel}-{index}</desc>\n')
                handle.write("  </programme>\n")
                start = end
        handle.write("</tv>\n")


if __name__ == "__main__":
    main()

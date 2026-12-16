"""Check native home rows without restarting, tapping or reading media metadata."""

import argparse
from dataclasses import dataclass, field
import re
import subprocess

from integrate import CODE, HOST, MODULE, TARGET, VERSION, require


# dumpsys prints parent-relative bounds. A leading minus is common on native tab wrappers.
VIEW = re.compile(r'^( *)([\w.$]+)\{\w+ ([VIG]\S+) (\S+)[^}\n]*? '
                  r'(-?\d+),(-?\d+)-(-?\d+),(-?\d+)(?=[ }])(?: #([\da-f]+)\b)?', re.M)


@dataclass(eq=False)
class View:
    name: str
    flags: str
    box: tuple[int, int, int, int]
    resource: str | None
    parent: 'View | None'
    children: list['View'] = field(default_factory=list)
    selected: bool = False

    @property
    def shown(self):
        return self.flags.startswith('V') and (self.parent is None or self.parent.shown)

    @property
    def height(self):
        return self.box[3] - self.box[1]

    def ends_at(self, width, bottom):
        return self.box[0] == 0 and self.box[2:] == (width, bottom) and 0 <= self.box[1] < bottom

    @property
    def clickable(self):
        return self.flags[6:7] == 'C'

    def subtree(self):
        yield self
        for child in self.children:
            yield from child.subtree()


def view_tree(block):
    """Only two spaces of additional indentation establish a direct child."""
    stack = []
    for match in VIEW.finditer(block):
        indent, name, flags, state, left, top, right, bottom, resource = match.groups()
        while stack and stack[-1][0] >= len(indent):
            stack.pop()
        parent = stack[-1][1] if stack and stack[-1][0] + 2 == len(indent) else None
        view = View(name, flags, tuple(map(int, (left, top, right, bottom))), resource, parent,
                    selected=state[2:3] == 'S')
        if parent:
            parent.children.append(view)
        stack.append((len(indent), view))
        yield view


def host(views, resource, name):
    found = [v for v in views if v.resource == resource]
    require(len(found) == 1 and found[0].name == name and found[0].flags.startswith('V'),
            f'Expected one visible {name} #{resource}')
    return found[0]


def home_rows(dump, pid):
    activities = re.split(r'(?m)^\s*ACTIVITY ', dump)[1:]
    focused = [block for block in activities if re.search(r'\bmHasWindowFocus=true\b', block)]
    require(len(focused) == 1, 'Expected one focused activity. Close dialogs and return to home.')
    block = focused[0]
    header = block.splitlines()[0]
    home = re.escape(f'{TARGET}/{HOST}.activity.') + r'(?:MainActivity|IconChange\w*Alias)\s'
    require(re.match(home, header) and f'pid={pid}' in header.split(),
            'Wrong activity or process changed')
    views = list(view_tree(block))

    decors = [v for v in views if v.name.endswith('.DecorView')]
    require(len(decors) == 1, 'Expected one decor')
    decor = decors[0]
    width = decor.box[2] - decor.box[0]
    nav = host(views, '7f09062a', HOST + '.theme.ui.NavigationTabLayout')
    left, top, right, bottom = nav.box
    ancestor = nav.parent
    while ancestor and ancestor is not decor:
        require(ancestor.flags.startswith('V'), 'Navigation ancestor hidden')
        left, right = left + ancestor.box[0], right + ancestor.box[0]
        top, bottom = top + ancestor.box[1], bottom + ancestor.box[1]
        ancestor = ancestor.parent
    require(ancestor is decor and decor.flags.startswith('V') and left == 0 and right == width > 0
            and decor.height // 2 < top < bottom <= decor.height and decor.height - bottom <= nav.height * 1.5,
            'Navigation is not a full-width row near the bottom of the focused decor')
    return views, nav, width


def mini_frame(views, nav, width):
    stack = host(views, '7f092128', 'android.widget.LinearLayout')
    mini = host(views, '7f092127', HOST + '.module.minibar.widget.MiniBarContainer')
    require(stack.parent is nav.parent and mini.parent is stack, 'Wrong native mini hierarchy')
    require(stack.ends_at(width, nav.box[1]) and mini.ends_at(width, stack.height),
            'Mini must fill the last row immediately above navigation')
    if any(child.resource == '7f09213a' for child in mini.children):
        shadow = host(views, '7f09521b', 'android.view.View')
        frame = host(views, '7f09213a', 'android.widget.LinearLayout')
        queue = host(views, '7f092126', 'android.widget.FrameLayout')
        require(mini.children == [shadow, frame] and frame.clickable and not shadow.clickable and
                shadow.box == (0, 0, width, frame.box[1]) and frame.ends_at(width, mini.height) and
                abs(shadow.height * 54 - nav.height * 20) <= 2 * nav.height,
                'Unexpected inline mini shadow or root')
        left, top, right, bottom = queue.box
        require(0 < left < right == width and 0 <= top < bottom <= frame.height,
                'Queue must remain at the end of the inline mini')
    else:
        queue = None
        frame = host(views, '7f092141', 'android.widget.FrameLayout')
        require(frame.parent is mini and frame.box == (0, 0, width, mini.height), 'Wrong mini content frame')
    # 49 dp versus 54 dp: reject treating an entire two-row guide stack as the player.
    require(abs(frame.height * 54 - nav.height * 49) <= 2 * nav.height, 'Unexpected mini row height')
    others = [v for v in stack.children if v is not mini and v.flags.startswith('V')]
    require((mini.box[1] == 0 or others) and all(0 <= v.box[1] < v.box[3] <= mini.box[1] for v in others),
            'Missing or overlapping guest guide')
    return frame, queue


def native_selection(nav, width):
    """Read a one-based position, never the tab text or a hidden badge's selected flag."""
    require(nav.flags[2:3] == 'E' and 3 <= len(nav.children) <= 7, 'Expected 3–7 native tabs')
    selected = []
    edge = 0
    for index, tab in enumerate(nav.children, 1):
        left, top, right, bottom = tab.box
        # The host wraps each hit target in a frame extending above the clipped row.
        require(tab.name == 'android.widget.FrameLayout' and tab.shown and not tab.clickable and
                left == edge < right and top <= 0 < bottom <= nav.height,
                'Expected contiguous native tab frames')
        edge = right
        targets = [v for v in tab.subtree() if v.clickable and v.shown]
        require(len(targets) == 1 and targets[0].parent is tab and targets[0].flags[2:3] == 'E' and
                targets[0].box == (0, 0, right - left, bottom - top), 'Invalid native tab target')
        target = targets[0]
        captions = [v for v in target.children if v.resource == '7f090e97']
        require(len(captions) == 1 and captions[0].shown and captions[0].name.endswith('TextView'),
                'Expected a visible native tab caption')
        caption = captions[0]
        x, y, x2, y2 = caption.box
        require(0 <= x < x2 <= right - left and 0 <= top + y < top + y2 <= bottom,
                'Native tab caption outside the visible row')
        if tab.selected or target.selected or caption.selected:
            selected.append(index)
    require(edge == width and len(selected) == 1, 'Expected full-width tabs and one selected tab')
    return selected[0]


def native_mini_height(views, nav, width, require_mini):
    # A GONE container may still own a VISIBLE, zero-sized flipper. Never count it as a player.
    if not any(v.resource in ('7f092127', '7f092141', '7f09213a', '7f092139') and v.shown for v in views):
        require(not require_mini, 'No visible native mini player')
        return 0
    frame, queue = mini_frame(views, nav, width)
    if queue is not None:
        root = frame
        require(queue.parent is root and root.children[-1] is queue, 'Native queue not at the end of the inline row')
    else:
        root = host(views, '7f09213a', HOST + '.ui.MiniNewStyleRootView')
        left, top, right, bottom = root.box
        require(root.parent is frame and 0 <= left < right <= width and 0 <= top < bottom <= frame.height,
                'Invalid native mini root')
    disc = host(views, '7f092139', HOST + '.module.minibar.widget.myflipper.MiniPlayerDiscViewFlipper')
    left, top, right, bottom = disc.box
    end = queue.box[0] if queue else root.box[2] - root.box[0]
    require(disc.parent is root and disc.shown and disc.flags[2:3] == root.flags[2:3] == 'E' and
            (root.clickable or disc.clickable) and 0 <= left < right <= end and 0 <= top < bottom <= root.height,
            'Missing or misplaced native player entry')
    return frame.height


@dataclass(frozen=True)
class Dock:
    width: int
    height: int
    mini: bool
    tabs: int
    selected: int


def check_dock(dump, pid, require_mini=False):
    views, nav, width = home_rows(dump, pid)
    require(not any(v.name.startswith(MODULE + '.') for v in views), 'Module view remains on home')
    selected = native_selection(nav, width)
    height = native_mini_height(views, nav, width, require_mini)
    return Dock(width, nav.height + height, height > 0, len(nav.children), selected)


def check_version(package):
    require(re.search(r'\bversionCode=' + re.escape(CODE) + r'(?=\s|$)', package) and
            re.search(r'\bversionName=' + re.escape(VERSION) + r'(?=\s|$)', package),
            f'Only the verified {VERSION}/{CODE} host layout is supported')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('-s', '--serial', required=True)
    parser.add_argument('--native', action='store_true', help=argparse.SUPPRESS)  # Existing device check commands.
    parser.add_argument('--require-mini', action='store_true', help='Require a visible native mini player')
    args = parser.parse_args()

    def shell(*cmd):
        result = subprocess.run(['adb', '-s', args.serial, 'shell', *cmd], capture_output=True,
                                text=True, errors='replace', timeout=20)
        require(result.returncode == 0, f'ADB {cmd[0]} failed; check the device and integrated app')
        return result.stdout.strip()

    pid = shell('pidof', TARGET)
    require(pid.isdecimal(), 'No unique integrated process')
    check_version(shell('dumpsys', 'package', TARGET))
    dock = check_dock(shell('dumpsys', 'activity', TARGET), pid, args.require_mini)
    require(pid == shell('pidof', TARGET), 'Integrated process changed')
    print(f'PASS: {TARGET} pid={pid}, native home dock {dock.width}x{dock.height}, '
          f'tabs={dock.tabs}, selected={dock.selected} (1-based), mini={"visible" if dock.mini else "hidden"}')


if __name__ == '__main__':
    try:
        main()
    except (OSError, subprocess.TimeoutExpired) as error:
        raise SystemExit(str(error)) from None

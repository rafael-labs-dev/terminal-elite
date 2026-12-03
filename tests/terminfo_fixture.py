"""Exercise the actual ncurses implementation against the independent PTY."""
import curses

def run(screen):
    assert curses.has_colors()
    curses.start_color()
    assert curses.COLORS >= 256
    curses.init_pair(1, 196, 17)
    screen.keypad(True)
    screen.timeout(4000)
    screen.clear()
    screen.addstr(1, 2, "ELITE READY", curses.color_pair(1) | curses.A_BOLD)
    screen.addch(5,2,curses.ACS_ULCORNER)
    screen.addch(5,3,curses.ACS_HLINE)
    screen.addch(5,4,curses.ACS_URCORNER)
    screen.addch(6,2,curses.ACS_VLINE)
    screen.refresh()
    expected = [curses.KEY_UP, curses.KEY_F1, curses.KEY_F12, curses.KEY_HOME, ord("q")]
    for i, key in enumerate(expected):
        actual = screen.getch()
        if actual != key:
            raise RuntimeError(f"key {i}: expected {key}, got {actual}")
        screen.addstr(3, 2, f"PASS {i+1}")
        screen.refresh()
    screen.keypad(False)

curses.wrapper(run)
print("ELITE NCURSES OK", flush=True)

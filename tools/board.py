#!/usr/bin/env python3
"""Maintain the local Markdown board using Python's standard library."""
import argparse
from contextlib import contextmanager
from datetime import datetime, timezone
import fcntl
import os
from pathlib import Path
import re
import subprocess
import tempfile

def tracker_root():
    here = Path(__file__).resolve().parents[1]
    found = subprocess.run(['git', '-C', str(here), 'rev-parse', '--path-format=absolute', '--git-common-dir'],
                           capture_output=True, text=True)
    return Path(found.stdout.strip()).parent if found.returncode == 0 else here


ROOT = tracker_root()
TRACKER_GUIDE = 'docs/agents/issue-tracker.md'
ISSUES = ROOT / '.scratch/alamos/issues'
HISTORY = ISSUES.parent / 'history.md'
HISTORY_LINE = re.compile(r'^- (\d{2,}|[A-Z]{2,5}) (done|cancelled) (\d{4}-\d{2}-\d{2}) (.+)$')
CLOSED_STATES = ('done', 'cancelled')
BOARD = ROOT / 'BOARD.md'
FALLBACK_PULL_URL = 'https://github.com/Xget7/alamos-android/pull/'
PULL_PATH = '/pull/'
REMOTE = 'origin'
REMOTE_URL = re.compile(r'^(?:https?://|ssh://)?(?:[^@/]+@)?([^/:]+)(?::\d+)?[:/]([^/].*?)(?:\.git)?/?$')
STATES = ('backlog', 'ready', 'in-progress', 'blocked', 'review', 'done', 'cancelled')
QUEUES = ('current', 'next', 'later')
FIELDS = ('Status', 'State', 'Queue', 'Milestone', 'Owner', 'Updated', 'Branch',
          'PR', 'Evidence', 'Resolution', 'Next action', 'Tags')
TRIAGE = ('needs-triage', 'needs-info', 'ready-for-agent', 'ready-for-human', 'wontfix')


def pull_url(remote_url):
    found = REMOTE_URL.match(remote_url.strip())
    if not found:
        return FALLBACK_PULL_URL
    host, path = found.groups()
    return f'https://{host}/{path}{PULL_PATH}'


def origin_pull_url():
    found = subprocess.run(['git', '-C', str(ROOT), 'remote', 'get-url', REMOTE], capture_output=True, text=True)
    return pull_url(found.stdout) if found.returncode == 0 else FALLBACK_PULL_URL


@contextmanager
def locked():
    if not ISSUES.is_dir():
        raise ValueError(f'{ISSUES} does not exist. The tracker is local and git ignores it; {TRACKER_GUIDE} tells how to start one.')
    with (ISSUES.parent / '.board.lock').open('a') as handle:
        fcntl.flock(handle, fcntl.LOCK_EX)
        yield


def atomic_write(path, text):
    with tempfile.NamedTemporaryFile(mode='w', dir=path.parent, delete=False) as tmp:
        tmp.write(text)
        name = tmp.name
    try:
        os.replace(name, path)
    finally:
        if os.path.exists(name):
            os.unlink(name)


def read_history():
    closed = {}
    lines = HISTORY.read_text().splitlines() if HISTORY.exists() else []
    for line in lines[1:]:
        if not line.strip():
            continue
        found = HISTORY_LINE.match(line)
        if not found:
            raise ValueError(f'{HISTORY.name}: bad line {line!r}')
        number, state, day, title = found.groups()
        if number in closed:
            raise ValueError(f'{HISTORY.name}: duplicate ticket {number}')
        closed[number] = {'number': number, 'State': state, 'day': day, 'title': title}
    return closed


def history_line(ticket):
    return f"- {ticket['number']} {ticket['State']} {datetime.now(timezone.utc).date().isoformat()} {ticket['title']}"


def read_tickets():
    tickets = {}
    for path in sorted(ISSUES.glob('*.md'), key=lambda p: p.name):
        body = path.read_text()
        title = re.match(r'# (\d{2,}|[A-Z]{2,5}): (.+)', body)
        if not title:
            raise ValueError(f'{path.name}: missing title with a number or an epic code')
        number, label = title.groups()
        if number in tickets:
            raise ValueError(f'duplicate ticket {number}')
        header = body.split('\n## ', 1)[0]
        fields = dict(re.findall(r'^([A-Za-z ]+): (.*)$', header, re.M))
        for field in FIELDS:
            if not fields.get(field):
                raise ValueError(f'{number}: missing {field}')
        tickets[number] = dict(fields, number=number, title=label, body=body, path=path,
                               tags=[tag.strip() for tag in fields['Tags'].split(',')],
                               deps=re.findall(r'\b\d{2}\b', fields.get('Blocked by', '')))
    return tickets


def is_open(ticket):
    return ticket['State'] not in CLOSED_STATES


def is_epic(ticket):
    return ticket.get('Type') == 'epic'


def tracks(tickets):
    steps = sorted((t for t in tickets.values() if is_open(t) and not is_epic(t)), key=lambda t: int(t['number']))
    epics = [t for t in tickets.values() if is_epic(t) and is_open(t)]
    first = lambda epic: next((int(t['number']) for t in steps if t.get('Task') == epic['number']), 10 ** 6)
    epics.sort(key=lambda epic: (first(epic), epic['number']))
    grouped = [(epic, [t for t in steps if t.get('Task') == epic['number']]) for epic in epics]
    codes = {epic['number'] for epic in epics}
    loose = [t for t in steps if t.get('Task') not in codes]
    return grouped, loose


def validate(tickets, closed):
    visiting, visited = set(), set()
    for number in tickets.keys() & closed.keys():
        raise ValueError(f'{number}: the ticket is open and in {HISTORY.name}')


    def state(number):
        return closed[number]['State'] if number in closed else tickets[number]['State']

    def walk(number):
        if number in visiting:
            raise ValueError(f'dependency cycle at {number}')
        if number in visited:
            return
        visiting.add(number)
        for dep in tickets[number]['deps']:
            if dep in closed:
                continue
            if dep not in tickets:
                raise ValueError(f'{number}: missing dependency {dep}')
            walk(dep)
        visiting.remove(number)
        visited.add(number)

    for number, ticket in tickets.items():
        walk(number)
        if ticket['State'] not in STATES or ticket['Queue'] not in QUEUES:
            raise ValueError(f'{number}: invalid state/queue')
        if is_epic(ticket):
            if not re.fullmatch(r'[A-Z]{2,5}', number) or ticket.get('Task') != number:
                raise ValueError(f'{number}: an epic is named by its code, and its Task field is the same code')
            if ticket['deps']:
                raise ValueError(f'{number}: an epic has no blockers; its steps have them')
        else:
            if not number.isdigit():
                raise ValueError(f'{number}: a step is named by a number; only an epic has a code')
            later = [d for d in ticket['deps'] if int(d) >= int(number)]
            if later:
                raise ValueError(f'{number}: blocked by {later}; numbers follow the implementation order, so a blocker has a lower number')
        if ticket['Status'] not in TRIAGE:
            raise ValueError(f'{number}: invalid triage role')
        tags = ticket['tags']
        if len(tags) != len(set(tags)) or any(not re.fullmatch(r'[a-z][a-z0-9-]*', tag) for tag in tags):
            raise ValueError(f'{number}: tags must be unique lowercase slugs separated by commas')
        unresolved = [d for d in ticket['deps'] if state(d) != 'done']
        if ticket['State'] in ('ready', 'in-progress', 'review', 'done') and unresolved:
            raise ValueError(f'{number}: unresolved blockers {unresolved}')
        if ticket['State'] in ('ready', 'in-progress') and ticket['Status'] not in ('ready-for-agent', 'ready-for-human'):
            raise ValueError(f'{number}: ready work needs a ready triage role')
        if ticket['State'] in ('in-progress', 'blocked', 'review') and ticket['Owner'] == 'unassigned':
            raise ValueError(f'{number}: assign an owner')
        if ticket['State'] == 'done':
            if '- [ ]' in ticket['body'] or '- [x]' not in ticket['body']:
                raise ValueError(f'{number}: completion requires checked acceptance criteria')
            if ticket['Evidence'] == 'none' or ticket['Resolution'] == 'none':
                raise ValueError(f'{number}: completion requires evidence and resolution')
        if ticket['State'] == 'cancelled' and ticket['Resolution'] == 'none':
            raise ValueError(f'{number}: cancellation requires a reason')


def cell(value):
    return value.replace('|', '\\|').replace('\n', ' ')


def render(tickets, closed, pulls_at=FALLBACK_PULL_URL):
    root_link = lambda path: path.relative_to(ROOT).as_posix()
    grouped, loose = tracks(tickets)
    open_count = sum(1 for t in tickets.values() if not is_epic(t))
    track_count = len(grouped)

    def name(ticket):
        return f"[{ticket['number']} {cell(ticket['title'])}]({root_link(ticket['path'])})"

    def blockers(ticket):
        waiting = [d for d in ticket['deps'] if (closed[d] if d in closed else tickets[d])['State'] != 'done']
        return ', '.join(waiting) or '-'

    def pulls(ticket):
        numbers = dict.fromkeys(re.findall(r'/pull/(\d+)', ticket['PR']))
        return ', '.join(f'[#{n}]({pulls_at}{n})' for n in numbers) or '-'

    def owner(ticket):
        return '-' if ticket['Owner'] == 'unassigned' else ticket['Owner']

    lines = ['# Board', '',
             f'{open_count} open tickets in {track_count} epics. '
             f'Closed tickets: [history]({root_link(HISTORY)}) ({len(closed)}).', '',
             '[Roadmap](ROADMAP.md) · [Plan](.scratch/alamos/plan.md) · '
             '[Spec](.scratch/alamos/spec.md)', '',
             'Ticket numbers follow the implementation order.', '',
             '## Now', '',
             '| Epic | Ticket | State | Owner | PR | Next action |',
             '| --- | --- | --- | --- | --- | --- |']
    for epic, steps in grouped:
        for t in steps[:1]:
            lines.append(f"| {epic['number']} | {name(t)} | {t['State']} | {owner(t)} | {pulls(t)} | {cell(t['Next action'])} |")
    lines.append('')
    for epic, steps in (*grouped, (None, loose)):
        if epic is None and not steps:
            continue
        heading = f"## [{epic['number']}: {cell(epic['title'])}]({root_link(epic['path'])})" if epic else '## No epic'
        lines.extend([heading, ''])
        if not steps:
            lines.extend(['None.', ''])
            continue
        lines.extend(['| Ticket | State | Blocked by | PR |', '| --- | --- | --- | --- |'])
        for t in steps:
            lines.append(f"| {name(t)} | {t['State']} | {blockers(t)} | {pulls(t)} |")
        lines.append('')
    return '\n'.join(lines).rstrip() + '\n'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest='command', required=True)
    for name in ('render', 'check'):
        commands.add_parser(name)
    listing = commands.add_parser('list')
    listing.add_argument('--tag', action='append', default=[], help='match every supplied tag')
    listing.add_argument('--state', choices=STATES)
    listing.add_argument('--queue', choices=QUEUES)
    listing.add_argument('--milestone')
    listing.add_argument('--type', dest='ticket_type')
    listing.add_argument('--task', help='epic code, e.g. ORCH')
    update = commands.add_parser('update')
    update.add_argument('ticket', help='ticket number, e.g. 01, or epic code, e.g. ORCH')
    for flag, values in [('state', STATES), ('queue', QUEUES), ('triage', TRIAGE)]:
        update.add_argument('--' + flag, choices=values)
    for flag in ('owner', 'pr', 'branch', 'evidence', 'resolution', 'next-action', 'tags'):
        update.add_argument('--' + flag)
    args = parser.parse_args()
    with locked():
        tickets = read_tickets()
        closed = read_history()
        if args.command == 'update':
            number = args.ticket.zfill(2) if args.ticket.isdigit() else args.ticket.upper()
            if number in closed:
                raise ValueError(f'ticket {number} is closed; its line in {HISTORY.name} is all that stays')
            if number not in tickets:
                raise ValueError(f'unknown ticket {number}')
            t = tickets[number]
            body = t['body']
            changes = {'Updated': datetime.now(timezone.utc).isoformat(timespec='seconds')}
            for field, attr in [('State', 'state'), ('Queue', 'queue'), ('Status', 'triage'),
                                ('Owner', 'owner'), ('PR', 'pr'), ('Branch', 'branch'),
                                ('Evidence', 'evidence'), ('Resolution', 'resolution'),
                                ('Next action', 'next_action'), ('Tags', 'tags')]:
                value = getattr(args, attr)
                if value is not None:
                    if not value.strip() or '\n' in value or '\r' in value:
                        raise ValueError(f'{field} must be one nonempty line')
                    changes[field] = value
            for field, value in changes.items():
                body, found = re.subn(r'^' + re.escape(field) + r': .*$', lambda _: field + ': ' + value, body, count=1, flags=re.M)
                if not found:
                    body = re.sub(r'^(Queue: .*)$', lambda m: m.group(1) + '\n' + field + ': ' + value, body, count=1, flags=re.M)
            candidate = dict(t, **changes, body=body)
            candidate['tags'] = [tag.strip() for tag in candidate['Tags'].split(',')]
            tickets[number] = candidate
            validate(tickets, closed)
            atomic_write(t['path'], body)
        else:
            validate(tickets, closed)
        finished = sorted(number for number, ticket in tickets.items() if not is_open(ticket))
        if finished and args.command == 'check':
            raise ValueError(f'closed tickets {finished} still have files; run python3 tools/board.py render')
        if finished and args.command != 'list':
            lines = HISTORY.read_text().splitlines() if HISTORY.exists() else ['# Closed tickets']
            lines += [history_line(tickets[number]) for number in finished]
            atomic_write(HISTORY, '\n'.join(lines) + '\n')
            for number in finished:
                ticket = tickets.pop(number)
                closed[number] = {'number': number, 'State': ticket['State'], 'title': ticket['title']}
                ticket['path'].unlink()
        expected = render(tickets, closed, origin_pull_url())
        if args.command == 'check':
            if not BOARD.exists() or BOARD.read_text() != expected:
                raise ValueError('BOARD.md is stale; run python3 tools/board.py render')
            print(f'OK: {len(tickets)} tickets, valid dependencies/lifecycle, board synchronized')
        elif args.command == 'list':
            if args.state in CLOSED_STATES:
                for c in closed.values():
                    if c['State'] == args.state:
                        print(f"{c['number']} {c['State']:11} {c['day']} {c['title']}")
                return
            for t in tickets.values():
                if not set(args.tag).issubset(t['tags']):
                    continue
                filters = [('State', args.state), ('Queue', args.queue),
                           ('Milestone', args.milestone), ('Type', args.ticket_type),
                           ('Task', args.task)]
                if any(value is not None and t.get(field) != value for field, value in filters):
                    continue
                print(f"{t['number']:5} {t.get('Task', '-'):6} {t['State']:11} {t['title']} [{', '.join(t['tags'])}]")
        else:
            atomic_write(BOARD, expected)
            print('Updated BOARD.md')


if __name__ == '__main__':
    try:
        main()
    except ValueError as error:
        raise SystemExit(str(error))

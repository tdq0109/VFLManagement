#!/usr/bin/env python3
"""
Generate a fresh PostgreSQL schema from CRM_Phase_1_v2.dbml (BE-13).

Why this exists
---------------
CRM_Phase_1_v2_migration.sql is a v1 -> v2 UPGRADE: only 10 CREATE TABLE statements (the
tables v2 adds) and ~630 ALTER/INDEX statements that assume the v1 tables already exist. Its
own header says so:

    -- Fresh DB: export CRM_Phase_1_v2.dbml, then run ONLY SECTION B inside BEGIN/COMMIT.

That export is not in the repository, so there has never been a way to build an empty v2
database -- which is what blocked every "run it against real PostgreSQL" item from BE-03
onwards. This script produces it.

What it emits
-------------
Tables, columns, primary keys, defaults, NOT NULL, named CHECK constraints, unique and
non-unique indexes, and composite foreign keys from the `Ref:` lines.

What it does NOT emit
---------------------
RLS policies, views, triggers and the crm_* helper functions. Those live in SECTION B of the
migration and must be applied after this file -- exactly as the header instructs. This script
deliberately does not duplicate them, so there is one source for each.

Usage
-----
    python tools/dbml_to_sql.py ../CRM_Phase_1_v2.dbml > src/main/resources/db/migration/V1__baseline_v2_schema.sql
"""
import re
import sys
from collections import OrderedDict


def strip_note(text):
    """Remove note: '...' / note: `...` from an attribute list, quotes included."""
    text = re.sub(r"note:\s*'(?:[^'\\]|\\.)*'", "", text)
    text = re.sub(r"note:\s*`(?:[^`\\]|\\.)*`", "", text)
    return text


def split_attrs(text):
    """Split a [a, b, c] attribute body on commas that are not inside quotes/backticks/parens."""
    parts, buf, depth = [], [], 0
    quote = None
    for ch in text:
        if quote:
            buf.append(ch)
            if ch == quote:
                quote = None
            continue
        if ch in "'`":
            quote = ch
            buf.append(ch)
            continue
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        if ch == "," and depth == 0:
            parts.append("".join(buf).strip())
            buf = []
            continue
        buf.append(ch)
    if buf:
        parts.append("".join(buf).strip())
    return [p for p in parts if p]


class Table:
    def __init__(self, name):
        self.name = name
        self.columns = OrderedDict()   # name -> dict(type, not_null, default, pk, increment, unique)
        self.indexes = []              # (cols[], unique)
        self.checks = []               # (expr, name)


def parse(dbml_text):
    tables = OrderedDict()
    refs = []

    lines = dbml_text.splitlines()
    i = 0
    current = None
    section = None  # None | 'indexes' | 'checks'

    while i < len(lines):
        raw = lines[i]
        line = raw.strip()
        i += 1

        if not line or line.startswith("//"):
            continue

        m = re.match(r"^Table\s+([A-Za-z_][A-Za-z0-9_]*)\s*(\[[^\]]*\])?\s*\{", line)
        if m:
            current = Table(m.group(1))
            tables[current.name] = current
            section = None
            continue

        m = re.match(r"^Ref:\s*(.+)$", line)
        if m:
            refs.append(m.group(1).strip())
            continue

        if current is None:
            continue

        if line.startswith("indexes"):
            section = "indexes"
            continue
        if line.startswith("checks"):
            section = "checks"
            continue
        if line.startswith("Note:"):
            continue
        if line == "}":
            if section:
                section = None
            else:
                current = None
            continue

        if section == "indexes":
            m = re.match(r"^\(([^)]*)\)\s*(\[[^\]]*\])?", line)
            if m:
                cols = [c.strip() for c in m.group(1).split(",")]
            else:
                m2 = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)\s*(\[[^\]]*\])?", line)
                if not m2:
                    continue
                cols = [m2.group(1)]
                m = m2
            unique = bool(m.group(2) and "unique" in m.group(2))
            current.indexes.append((cols, unique))
            continue

        if section == "checks":
            m = re.match(r"^`(.+)`\s*(?:\[(.*)\])?\s*$", line)
            if m:
                expr = m.group(1)
                name = None
                if m.group(2):
                    nm = re.search(r"name:\s*'([^']+)'", m.group(2))
                    if nm:
                        name = nm.group(1)
                current.checks.append((expr, name))
            continue

        # Column: name type [attrs]
        m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)\s+([A-Za-z_][A-Za-z0-9_]*(?:\s*\([^)]*\))?)\s*(\[(.*)\])?\s*$",
                     line)
        if not m:
            continue
        col_name = m.group(1)
        col_type = re.sub(r"\s+", "", m.group(2))
        attrs_body = strip_note(m.group(4) or "")
        attrs = split_attrs(attrs_body)

        # char(n) -> varchar(n). The DBML declares `currency char(3)`, but the running
        # database stores varchar and the JPA entities are mapped against it. Emitting char
        # here would make the generated schema disagree with production, and a test database
        # that disagrees with production cannot prove anything by validating against it.
        # Changing production to char(3) is a migration on live data, not this script's call.
        m_char = re.match(r"^char\((\d+)\)$", col_type)
        if m_char:
            col_type = "varchar(%s)" % m_char.group(1)

        info = {"type": col_type, "not_null": False, "default": None,
                "pk": False, "increment": False, "unique": False}
        for a in attrs:
            al = a.strip()
            if al == "pk":
                info["pk"] = True
            elif al == "increment":
                info["increment"] = True
            elif al == "not null":
                info["not_null"] = True
            elif al == "unique":
                info["unique"] = True
            elif al.startswith("default:"):
                info["default"] = al[len("default:"):].strip()
        current.columns[col_name] = info

    return tables, refs


def render_default(raw):
    """DBML default -> SQL literal. Backticks are raw SQL; quoted stays quoted."""
    raw = raw.strip()
    if raw.startswith("`") and raw.endswith("`"):
        return raw[1:-1]
    return raw


def emit(tables, refs):
    out = []
    out.append("-- V1 baseline: fresh PostgreSQL schema generated from CRM_Phase_1_v2.dbml")
    out.append("-- Generated by tools/dbml_to_sql.py (BE-13). Do not hand-edit; regenerate instead.")
    out.append("--")
    out.append("-- This is the FRESH-DATABASE export the migration file's header asks for:")
    out.append("--   \"Fresh DB: export CRM_Phase_1_v2.dbml, then run ONLY SECTION B\"")
    out.append("-- It creates tables, keys, defaults, checks, indexes and foreign keys.")
    out.append("-- RLS, views, triggers and the crm_* helper functions are NOT here -- they are")
    out.append("-- SECTION B of CRM_Phase_1_v2_migration.sql and are applied after this file, so")
    out.append("-- neither source duplicates the other.")
    out.append("")
    out.append("SET search_path = public, pg_catalog;")
    out.append("")

    for t in tables.values():
        out.append("CREATE TABLE public.%s (" % t.name)
        body = []
        for cname, c in t.columns.items():
            if c["pk"] and c["increment"]:
                coltype = "bigint GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY"
                body.append("  %s %s" % (cname, coltype))
                continue
            piece = "  %s %s" % (cname, c["type"])
            if c["not_null"]:
                piece += " NOT NULL"
            if c["default"] is not None:
                piece += " DEFAULT %s" % render_default(c["default"])
            if c["pk"]:
                piece += " PRIMARY KEY"
            if c["unique"]:
                piece += " UNIQUE"
            body.append(piece)
        for expr, name in t.checks:
            if name:
                body.append("  CONSTRAINT %s CHECK (%s)" % (name, expr))
            else:
                body.append("  CHECK (%s)" % expr)
        out.append(",\n".join(body))
        out.append(");")
        out.append("")

    out.append("-- Indexes")
    seq = 0
    for t in tables.values():
        for cols, unique in t.indexes:
            seq += 1
            kind = "UNIQUE INDEX" if unique else "INDEX"
            out.append("CREATE %s ix_v2_%03d ON public.%s (%s);"
                       % (kind, seq, t.name, ", ".join(cols)))
    out.append("")

    out.append("-- Foreign keys (composite, tenant-scoped as the model intends)")
    fk = 0
    for ref in refs:
        m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)\.\(([^)]*)\)\s*>\s*([A-Za-z_][A-Za-z0-9_]*)\.\(([^)]*)\)", ref)
        if m:
            src, scols, tgt, tcols = m.group(1), m.group(2), m.group(3), m.group(4)
        else:
            m = re.match(r"^([A-Za-z_][A-Za-z0-9_]*)\.([A-Za-z_][A-Za-z0-9_]*)\s*>\s*([A-Za-z_][A-Za-z0-9_]*)\.([A-Za-z_][A-Za-z0-9_]*)", ref)
            if not m:
                continue
            src, scols, tgt, tcols = m.group(1), m.group(2), m.group(3), m.group(4)
        if src not in tables or tgt not in tables:
            continue
        scols = ", ".join(c.strip() for c in scols.split(","))
        tcols = ", ".join(c.strip() for c in tcols.split(","))
        fk += 1
        out.append("ALTER TABLE public.%s ADD CONSTRAINT fk_v2_%03d FOREIGN KEY (%s) "
                   "REFERENCES public.%s (%s);" % (src, fk, scols, tgt, tcols))
    out.append("")
    return "\n".join(out)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(2)
    with open(sys.argv[1], encoding="utf-8") as fh:
        text = fh.read()
    tables, refs = parse(text)
    sys.stderr.write("parsed %d tables, %d refs\n" % (len(tables), len(refs)))
    print(emit(tables, refs))


if __name__ == "__main__":
    main()

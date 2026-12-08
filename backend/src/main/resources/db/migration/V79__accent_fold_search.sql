-- =============================================================================
-- V79 — Accent-insensitive search: typing "nguyen van an" finds "Nguyễn Văn An".
--
--   vfl_fold(text): NFC-normalise (iOS / macOS may send decomposed marks), map every Vietnamese
--   accented letter, upper and lower case, to its plain letter, then lower-case. Upper-case letters
--   are mapped explicitly because lower() leaves non-ASCII letters untouched when the database
--   ctype is C.
--
--   Search queries compare vfl_fold(column) LIKE vfl_fold('%' || :q || '%').
--   IMMUTABLE so an expression index can be added later if a table grows large.
-- Re-runnable.
-- =============================================================================
SET search_path = public, pg_catalog;

CREATE OR REPLACE FUNCTION public.vfl_fold(s text)
    RETURNS text
    LANGUAGE sql
    IMMUTABLE
    PARALLEL SAFE
    RETURNS NULL ON NULL INPUT
AS $$
SELECT lower(translate(normalize(s, NFC),
    'àáạảãâầấậẩẫăằắặẳẵèéẹẻẽêềếệểễìíịỉĩòóọỏõôồốộổỗơờớợởỡùúụủũưừứựửữỳýỵỷỹđ'
    || 'ÀÁẠẢÃÂẦẤẬẨẪĂẰẮẶẲẴÈÉẸẺẼÊỀẾỆỂỄÌÍỊỈĨÒÓỌỎÕÔỒỐỘỔỖƠỜỚỢỞỠÙÚỤỦŨƯỪỨỰỬỮỲÝỴỶỸĐ',
    'aaaaaaaaaaaaaaaaaeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyd'
    || 'AAAAAAAAAAAAAAAAAEEEEEEEEEEEIIIIIOOOOOOOOOOOOOOOOOUUUUUUUUUUUYYYYYD'))
$$;

COMMENT ON FUNCTION public.vfl_fold(text) IS
    'Accent-insensitive search key: Vietnamese letters without marks, lower case.';

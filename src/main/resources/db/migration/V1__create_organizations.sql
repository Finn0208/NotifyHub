CREATE TABLE organizations (
    id          bigint IDENTITY PRIMARY KEY,
    name        nvarchar(100)     NOT NULL,
    created_at  datetimeoffset(6) NOT NULL DEFAULT SYSUTCDATETIME()
);

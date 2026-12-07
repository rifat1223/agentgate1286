-- AgentGate schema. Column names follow Hibernate's default snake_case naming of the entity fields.

create table agents (
    client_id           varchar(64) primary key,
    display_name        varchar(200) not null,
    secret_hash         varchar(200) not null,
    clearance           varchar(16)  not null,
    enabled             boolean      not null default true,
    team                varchar(100),
    rate_per_second     integer,
    daily_quota         bigint,
    write_cap_per_hour  integer,
    created_at          timestamptz  not null
);

create table mcp_servers (
    id            varchar(64) primary key,
    url           varchar(500) not null,
    description   varchar(500),
    team          varchar(100),
    default_risk  varchar(16) not null,
    tool_prefix   varchar(40),
    created_at    timestamptz not null
);

create table tools (
    name              varchar(64) primary key,
    description       varchar(2000),
    kind              varchar(8)  not null,
    risk_level        varchar(16) not null,
    team              varchar(100),
    input_schema      text        not null,
    write_tool        boolean     not null,
    enabled           boolean     not null default true,
    http_method       varchar(8),
    base_url          varchar(500),
    path_template     varchar(500),
    query_params      varchar(1000),
    body_params       varchar(1000),
    mcp_server_id     varchar(64) references mcp_servers(id),
    upstream_name     varchar(200),
    timeout_ms        integer,
    rate_per_second   integer,
    daily_quota       bigint,
    max_result_chars  integer,
    created_at        timestamptz not null,
    updated_at        timestamptz not null,
    version           bigint      not null default 0
);

create table policy_versions (
    version       integer primary key,
    status        varchar(16) not null,
    document      text        not null,
    comment       varchar(500),
    created_by    varchar(100),
    created_at    timestamptz not null,
    activated_by  varchar(100),
    activated_at  timestamptz
);
-- At most one ACTIVE and one SHADOW version at any time.
create unique index policy_one_active on policy_versions (status) where status = 'ACTIVE';
create unique index policy_one_shadow on policy_versions (status) where status = 'SHADOW';

create table approvals (
    id                     varchar(36) primary key,
    call_id                varchar(36) not null,
    agent_id               varchar(64) not null,
    user_id                varchar(128),
    tool_name              varchar(64) not null,
    write_tool             boolean     not null,
    risk_level             varchar(16) not null,
    mode                   varchar(8)  not null,
    arguments_json         text        not null,
    edited_arguments_json  text,
    status                 varchar(16) not null,
    decided_by             varchar(100),
    decision_note          varchar(300),
    created_at             timestamptz not null,
    expires_at             timestamptz not null,
    decided_at             timestamptz,
    result_text            text,
    result_is_error        boolean     not null default false,
    version                bigint      not null default 0
);
create index approvals_status_expires on approvals (status, expires_at);

create table kill_switches (
    id              bigserial primary key,
    scope           varchar(16) not null,
    target          varchar(100) not null default '',
    reason          varchar(500) not null,
    active          boolean     not null default true,
    activated_by    varchar(100) not null,
    activated_at    timestamptz not null,
    deactivated_by  varchar(100),
    deactivated_at  timestamptz
);

create table alerts (
    id          bigserial primary key,
    type        varchar(40)  not null,
    subject     varchar(200) not null,
    message     varchar(2000) not null,
    created_at  timestamptz  not null
);

-- Append-only, hash-chained audit log (FR7). seq is assigned by the single audit writer.
create table audit_log (
    seq             bigint primary key,
    ts              timestamptz  not null,
    call_id         varchar(36)  not null,
    agent_id        varchar(64),
    user_id         varchar(128),
    tool_name       varchar(200),
    arguments       text,
    decision        varchar(16),
    rule_id         varchar(100),
    policy_version  integer,
    dry_run         varchar(4000),
    approval_id     varchar(36),
    approver        varchar(100),
    outcome         varchar(24)  not null,
    reason_code     varchar(40),
    message         varchar(4000),
    latency_ms      bigint       not null,
    overhead_ms     bigint       not null,
    trace_id        varchar(64),
    prev_hash       char(64)     not null,
    hash            char(64)     not null
);
create index audit_agent_ts on audit_log (agent_id, ts);
create index audit_user_ts on audit_log (user_id, ts);
create index audit_tool_ts on audit_log (tool_name, ts);
create index audit_call on audit_log (call_id);
create index audit_outcome on audit_log (outcome);

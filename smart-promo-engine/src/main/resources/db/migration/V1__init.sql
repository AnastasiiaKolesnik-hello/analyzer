create extension if not exists "uuid-ossp";

create table if not exists actions (
    id uuid primary key,
    user_id uuid not null,
    action_type text not null,
    ts timestamptz not null,
    payload jsonb
);

create index if not exists idx_actions_user_ts on actions (user_id, ts desc);

create table if not exists notifications (
    id uuid primary key default uuid_generate_v4(),
    user_id uuid not null,
    reason_code text not null,
    message text not null,
    created_at timestamptz not null default now(),
    visible_at timestamptz not null,
    cooldown_until timestamptz,
    period_key text,
    meta jsonb,
    unique (user_id, reason_code, period_key)
);

create index if not exists idx_notifications_user_visible
    on notifications (user_id, visible_at);

create table if not exists assoc_stats (
    product_a text not null,
    product_b text not null,
    cnt_ab bigint not null default 0,
    cnt_a bigint not null default 0,
    cnt_b bigint not null default 0,
    lift_cached double precision,
    primary key (product_a, product_b)
);

create table if not exists product_stats (
    product_id text not null,
    day_key date not null,
    qty_sum integer not null default 0,
    ewma double precision,
    ewvar double precision,
    primary key (product_id, day_key)
);

create table if not exists user_prod_stats (
    user_id uuid not null,
    product_id text not null,
    weekday_hist integer[] not null,
    hour_hist integer[] not null,
    last_weeks_mask integer not null default 0,
    last_purchase_at timestamptz,
    primary key (user_id, product_id)
);


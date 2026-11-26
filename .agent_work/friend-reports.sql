-- arco_friend_level_reports（2026-10-28 · 好友关系拓扑可行性报告获批）
-- 用途：用户端静默上报「我的好友中玩过该关卡」的 uid 列表（端点 ① levels/friend_rate），
--       供所有者离线聚合为好友关系拓扑图（ARCO-好友关系拓扑-可行性报告-2026-10-26.md §4）。
-- 🔴 隐私口径（用户 2026-10-28 批准的 PII 纪律变更）：持久化好友 uid（不含昵称/头像）；
--    RLS 无任何 policy ⇒ 直连读写一律拒绝，唯一写入口 = SECURITY DEFINER RPC（覆盖式刷新）；
--    全局读取仅 service_role（所有者导出）。语义：每个 (cloud_uid, level_id) 保留「最近一次上报」的列表。

create table if not exists public.arco_friend_level_reports (
    cloud_uid  text        not null,
    friend_uid text        not null,
    level_id   text        not null,
    first_seen timestamptz not null default now(),
    last_seen  timestamptz not null default now(),
    primary key (cloud_uid, friend_uid, level_id)
);

alter table public.arco_friend_level_reports enable row level security;

-- 覆盖式刷新 RPC：删本次列表之外的旧行（好友移除）→ 现有行刷新 last_seen → 新增行落 first_seen。
-- 身份取 JWT sub（与 arco_matches 等表同族口径）；未携带凭据一律拒绝。
create or replace function public.arco_submit_friend_reports(p_level_id text, p_friend_uids text[])
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_cloud_uid text;
begin
    v_cloud_uid := current_setting('request.jwt.claims', true)::json->>'sub';
    if v_cloud_uid is null or v_cloud_uid = '' then
        raise exception 'unauthorized';
    end if;

    delete from public.arco_friend_level_reports
     where cloud_uid = v_cloud_uid
       and level_id = p_level_id
       and (friend_uid <> all (coalesce(p_friend_uids, '{}'::text[]))
            or friend_uid is null);

    insert into public.arco_friend_level_reports (cloud_uid, friend_uid, level_id)
    select v_cloud_uid, u, p_level_id
      from unnest(coalesce(p_friend_uids, '{}'::text[])) as u
     where u is not null and u <> ''
    on conflict (cloud_uid, friend_uid, level_id)
    do update set last_seen = now();
end;
$$;

revoke all on function public.arco_submit_friend_reports(text, text[]) from public;
revoke all on function public.arco_submit_friend_reports(text, text[]) from anon;
grant execute on function public.arco_submit_friend_reports(text, text[]) to authenticated;

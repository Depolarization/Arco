-- arco_friend_level_reports 删冗余列 level_id（2026-11-01 用户裁决，已应用到云侧）
--
-- 背景：该列实测全表只有一个取值（7027512957 / 79 行 / 3 用户）。原因是上报链路每次
--       覆盖式刷新都会先删掉「同关卡之外」的旧行 ⇒ 表里永远只剩最近一次同步的那个关卡，
--       列本身不携带信息，却占着主键的一半。
--
-- 口径变更：表只存 (cloud_uid, friend_uid, first_seen, last_seen)，主键 (cloud_uid, friend_uid)。
--           关卡维度只保留在客户端本地（friend_rate 按关卡查、快照按关卡比对）。
--
-- 兼容策略（关键）：两个 RPC **保留 p_level_id 形参并给默认值**，函数体完全不使用它。
--   ① 老客户端（仍在传 p_level_id）→ 正常解析、照常写入，参数被忽略；
--   ② 新客户端（不传 p_level_id）→ 走默认值 null，同样正常解析。
--   ⇒ 无需强制升级客户端，也不会出现「找不到函数」(PGRST202)。
--
-- 执行顺序：先 replace 函数（新函数体不再引用该列）→ 摘主键 → 删列 → 以新列集重建主键。
--   放在同一事务里，客户端全程看不到「函数还在引用已删列」的中间态。

create or replace function public.arco_submit_friend_reports(
    p_level_id text default null,
    p_friend_uids text[] default '{}'::text[]
)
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

    -- 覆盖式刷新：删掉本次列表之外的行（好友移除）。p_level_id 仅为兼容保留，不参与任何判断。
    delete from public.arco_friend_level_reports
     where cloud_uid = v_cloud_uid
       and (friend_uid <> all (coalesce(p_friend_uids, '{}'::text[]))
            or friend_uid is null);

    insert into public.arco_friend_level_reports (cloud_uid, friend_uid)
    select v_cloud_uid, u
      from unnest(coalesce(p_friend_uids, '{}'::text[])) as u
     where u is not null and u <> ''
    on conflict (cloud_uid, friend_uid)
    do update set last_seen = now();
end;
$$;

create or replace function public.arco_submit_friend_report_delta(
    p_level_id text default null,
    p_added text[] default '{}'::text[],
    p_removed text[] default '{}'::text[]
)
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

    insert into public.arco_friend_level_reports (cloud_uid, friend_uid)
    select v_cloud_uid, u
      from unnest(coalesce(p_added, '{}'::text[])) as u
     where u is not null and u <> ''
    on conflict (cloud_uid, friend_uid)
    do update set last_seen = now();

    delete from public.arco_friend_level_reports
     where cloud_uid = v_cloud_uid
       and friend_uid = any (coalesce(p_removed, '{}'::text[]));
end;
$$;

-- 主键含该列：先摘约束、再删列、最后以 (cloud_uid, friend_uid) 重建主键。
-- 前置校验（已执行）：level_id 只有一个取值 ⇒ (cloud_uid, friend_uid) 本就唯一，无需去重。
alter table public.arco_friend_level_reports drop constraint arco_friend_level_reports_pkey;
alter table public.arco_friend_level_reports drop column level_id;
alter table public.arco_friend_level_reports
    add constraint arco_friend_level_reports_pkey primary key (cloud_uid, friend_uid);

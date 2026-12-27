select table_name, n, fingerprint from (
 select 'records' table_name,count(*) n,md5(string_agg(to_jsonb(w)::text,'' order by id)) fingerprint from work w
 union all select 'audit',count(*),md5(string_agg(to_jsonb(h)::text,'' order by seq)) from history h
 union all select 'files',count(*),md5(string_agg(encode(content,'hex'),'' order by id)) from files
 union all select 'links',count(*),md5(string_agg(to_jsonb(e)::text,'' order by src,dst,relation)) from edges e
 union all select 'change_updates',count(*),md5(string_agg(to_jsonb(u)::text,'' order by change_id,ticket)) from change_updates u
 union all select 'catalog',count(*),md5(string_agg(to_jsonb(c)::text,'' order by item,revision)) from catalog c
 union all select 'settings',count(*),md5(string_agg(to_jsonb(s)::text,'' order by name)) from settings s
 union all select 'tasks',count(*),md5(string_agg(to_jsonb(t)::text,'' order by id)) from tasks t
 union all select 'messages',count(*),md5(string_agg(to_jsonb(r)::text,'' order by id)) from replies r
) verified order by table_name;

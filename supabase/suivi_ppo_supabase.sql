-- Suivi-PPO : schéma Supabase. À exécuter une fois sur un projet vide.
-- Les utilisateurs sont dans auth.users. Lecture par RLS, écriture par apply_op seulement.
begin;

create sequence public.sync_rev;

do $do$
declare t text;
begin
  foreach t in array array['programmes','cycles','seances','exercices','prescriptions',
    'entrainements','performances','series','objectifs','reglages','records','recommandations_ia']
  loop
    execute format($q$create table public.%I (
      id uuid primary key,
      user_id uuid not null references auth.users on delete cascade,
      created_at timestamptz not null,
      updated_at timestamptz not null,
      deleted_at timestamptz,
      version int not null,
      rev bigint not null,
      unique (user_id, id))$q$, t);
    execute format('create index on public.%I (user_id, rev)', t);
    execute format('alter table public.%I enable row level security', t);
    execute format('create policy lecture on public.%I for select to authenticated using (user_id = (select auth.uid()))', t);
    execute format('revoke all on public.%I from anon, authenticated', t);
    execute format('grant select on public.%I to authenticated', t);
  end loop;
end $do$;

-- Les clés étrangères incluent user_id : impossible de référencer la ligne d'un autre compte.
alter table public.programmes add nom text not null;
alter table public.cycles
  add programme_id uuid not null,
  add debut date not null,
  add semaines_progression int not null check (semaines_progression > 0),
  add duree_semaines int not null check (duree_semaines > 0),
  add foreign key (user_id, programme_id) references public.programmes (user_id, id);
alter table public.seances
  add programme_id uuid not null,
  add nom text not null,
  add ordre int not null,
  add foreign key (user_id, programme_id) references public.programmes (user_id, id);
alter table public.exercices
  add code text not null,           -- stable, même si le nom change
  add nom text not null,
  add unique (user_id, code);
alter table public.prescriptions
  add seance_id uuid not null,
  add exercice_id uuid not null,
  add ordre int not null,
  add series int not null check (series > 0),
  add quantite numeric,
  add unite text not null,
  add charge_depart numeric,
  add type_charge text not null check (type_charge in ('kg','lest','PDC')),
  add regle text not null check (regle in ('charge','double','reps','temps','emom','max')),
  add palier numeric,
  add quantite_max numeric,
  add repos_s int,
  add options jsonb,               -- réglages de progression propres à l'exercice
  add foreign key (user_id, seance_id) references public.seances (user_id, id),
  add foreign key (user_id, exercice_id) references public.exercices (user_id, id);
alter table public.entrainements
  add seance_id uuid not null,
  add date_seance date not null,
  add statut text not null check (statut in ('en_cours','termine')),
  add mode text not null check (mode in ('Normal','Allégé','Import')),
  add foreign key (user_id, seance_id) references public.seances (user_id, id);
alter table public.performances
  add entrainement_id uuid not null,
  add exercice_id uuid not null,
  add prescription jsonb not null,  -- instantané figé
  add rpe numeric check (rpe between 1 and 10),
  add reussi boolean,
  add foreign key (user_id, entrainement_id) references public.entrainements (user_id, id),
  add foreign key (user_id, exercice_id) references public.exercices (user_id, id);
alter table public.series
  add performance_id uuid not null,
  add numero int not null check (numero > 0),
  add quantite numeric not null check (quantite >= 0),
  add charge_kg numeric check (charge_kg >= 0),
  add foreign key (user_id, performance_id) references public.performances (user_id, id);
alter table public.objectifs
  add seance_id uuid,
  add exercice_id uuid,
  add rang text not null check (rang in ('principal','secondaire')),
  add titre text not null,
  add indicateur jsonb not null,
  add echeance date,
  add priorite int not null,
  add avancement numeric not null check (avancement between 0 and 1),
  add source text not null check (source in ('manuel','auto')),
  add evalue_le timestamptz,
  add foreign key (user_id, seance_id) references public.seances (user_id, id),
  add foreign key (user_id, exercice_id) references public.exercices (user_id, id);
alter table public.reglages
  add cle text not null,
  add valeur jsonb not null,
  add unique (user_id, cle);
alter table public.records
  add exercice_id uuid not null,
  add type_record text not null,
  add valeur numeric not null,
  add date_record date,
  add foreign key (user_id, exercice_id) references public.exercices (user_id, id);
alter table public.recommandations_ia
  add seance_id uuid,
  add demande text not null,
  add contenu jsonb not null,
  add statut text not null check (statut in ('proposee','acceptee','refusee')),
  add foreign key (user_id, seance_id) references public.seances (user_id, id);

create index on public.performances (user_id, exercice_id);
create index on public.series (user_id, performance_id);
create index on public.entrainements (user_id, date_seance);

create table public.historique (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users on delete cascade,
  table_name text not null, row_id uuid not null,
  ancien jsonb not null, at timestamptz not null default now());
create table public.journal_sync (
  user_id uuid not null references auth.users on delete cascade,
  op_id uuid not null, table_name text not null, row_id uuid not null,
  resultat jsonb not null, at timestamptz not null default now(),
  primary key (user_id, op_id));
create table public.quota_ia (   -- réservé à la fonction Edge (service_role)
  user_id uuid not null references auth.users on delete cascade,
  jour date not null, n int not null,
  primary key (user_id, jour));

alter table public.historique enable row level security;
alter table public.journal_sync enable row level security;
alter table public.quota_ia enable row level security;
create policy lecture on public.historique for select to authenticated using (user_id = (select auth.uid()));
create policy lecture on public.journal_sync for select to authenticated using (user_id = (select auth.uid()));
revoke all on public.historique, public.journal_sync, public.quota_ia from anon, authenticated;
grant select on public.historique, public.journal_sync to authenticated;

create function public.figer_prescription() returns trigger language plpgsql as $$
begin
  if new.prescription is distinct from old.prescription then
    raise exception 'La prescription d''une performance est figée';
  end if;
  return new;
end $$;
create trigger figer before update on public.performances
  for each row execute function public.figer_prescription();

-- Écriture unique, idempotente, avec contrôle de version. base_version = 0 pour une création.
create function public.apply_op(p_op_id uuid, p_table text, p_id uuid, p_base_version int, p_data jsonb)
returns jsonb language plpgsql security definer set search_path = public as $$
declare
  uid uuid := auth.uid();
  cur jsonb; res jsonb; ligne jsonb; cols text;
begin
  if uid is null then raise exception 'Non authentifié'; end if;
  if p_table is null or p_table <> all (array['programmes','cycles','seances','exercices','prescriptions',
    'entrainements','performances','series','objectifs','reglages','records','recommandations_ia'])
  then raise exception 'Table interdite'; end if;

  -- Un seul écrivain par compte : l'ordre des rev suit l'ordre des validations.
  perform pg_advisory_xact_lock(hashtextextended(uid::text, 0));
  select resultat into res from journal_sync where user_id = uid and op_id = p_op_id;
  if found then return res; end if;

  execute format('select to_jsonb(t) from %I t where id = $1', p_table) into cur using p_id;
  if cur is not null and (cur->>'user_id')::uuid <> uid then raise exception 'Accès refusé'; end if;

  if coalesce((cur->>'version')::int, 0) is distinct from p_base_version then
    res := jsonb_build_object('statut', 'conflit', 'serveur', cur);
  else
    ligne := coalesce(cur, '{}'::jsonb)
      || (p_data - array['id','user_id','version','rev','created_at','updated_at'])
      || jsonb_build_object('id', p_id, 'user_id', uid,
           'version', p_base_version + 1, 'rev', nextval('sync_rev'),
           'created_at', coalesce(cur->>'created_at', now()::text), 'updated_at', now());
    if cur is null then
      execute format('insert into %I select * from jsonb_populate_record(null::public.%I, $1)', p_table, p_table)
        using ligne;
    else
      insert into historique (user_id, table_name, row_id, ancien) values (uid, p_table, p_id, cur);
      select string_agg(format('%I = n.%I', column_name, column_name), ', ') into cols
        from information_schema.columns
        where table_schema = 'public' and table_name = p_table and column_name not in ('id','user_id');
      execute format('update %I t set %s from jsonb_populate_record(null::public.%I, $1) n where t.id = $2 and t.user_id = $3',
        p_table, cols, p_table) using ligne, p_id, uid;
    end if;
    res := jsonb_build_object('statut', 'applique', 'version', p_base_version + 1);
  end if;

  insert into journal_sync (user_id, op_id, table_name, row_id, resultat)
    values (uid, p_op_id, p_table, p_id, res);
  return res;
end $$;

revoke all on function public.apply_op(uuid, text, uuid, int, jsonb) from public, anon;
grant execute on function public.apply_op(uuid, text, uuid, int, jsonb) to authenticated;

commit;

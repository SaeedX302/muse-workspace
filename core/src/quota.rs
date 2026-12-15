use crate::model::{Account, Quota};

/// Pembacaan yang gagal (`None`) tidak menghapus nilai lama.
pub fn merge(old: Option<Quota>, fresh: Option<Quota>) -> Option<Quota> {
    fresh.or(old)
}

/// Akun login dengan kuota paling longgar, selain `exclude`.
pub fn best<'a>(accounts: &'a [Account], exclude: &str) -> Option<&'a Account> {
    accounts
        .iter()
        .filter(|a| a.id != exclude && a.logged_in == Some(true))
        .filter_map(|a| Some((rank(a)?, a)))
        .min_by_key(|(rank, _)| *rank)
        .map(|(_, a)| a)
}

/// `(tingkat, persen terpakai)`, makin kecil makin baik. `None` berarti habis.
fn rank(account: &Account) -> Option<(u8, u8)> {
    let Some(q) = &account.quota else { return Some((2, 0)) };
    match (q.plan_used_percent, q.extra_used_percent) {
        (Some(plan), _) if plan < 100 => Some((0, plan)),
        (Some(_), Some(extra)) if extra < 100 => Some((1, extra)),
        (Some(_), _) => None,
        (None, _) => Some((2, 0)),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn acc(id: &str, plan: Option<u8>, extra: Option<u8>) -> Account {
        Account {
            id: id.into(),
            logged_in: Some(true),
            quota: Some(Quota { plan_used_percent: plan, extra_used_percent: extra, ..Default::default() }),
            ..Default::default()
        }
    }

    fn best_id(accounts: &[Account], exclude: &str) -> Option<String> {
        best(accounts, exclude).map(|a| a.id.clone())
    }

    #[test]
    fn failed_refresh_keeps_old() {
        let q = Quota { plan_used_percent: Some(40), updated_at_ms: 123, ..Default::default() };
        assert_eq!(merge(Some(q.clone()), None), Some(q));
    }

    #[test]
    fn fresh_quota_replaces_old() {
        let old = Quota { plan_used_percent: Some(40), ..Default::default() };
        let new = Quota { plan_used_percent: Some(5), ..Default::default() };
        assert_eq!(merge(Some(old), Some(new.clone())), Some(new));
    }

    #[test]
    fn best_prefers_lowest_usage() {
        let list = [acc("a", Some(80), None), acc("b", Some(20), None), acc("c", Some(50), None)];
        assert_eq!(best_id(&list, ""), Some("b".into()));
    }

    #[test]
    fn best_uses_extra_when_plan_is_empty() {
        let list = [acc("a", Some(100), None), acc("b", Some(100), Some(30))];
        assert_eq!(best_id(&list, ""), Some("b".into()));
    }

    #[test]
    fn best_saves_extra_while_a_plan_remains() {
        let list = [acc("a", Some(100), Some(0)), acc("b", Some(90), None)];
        assert_eq!(best_id(&list, ""), Some("b".into()));
    }

    #[test]
    fn best_skips_logged_out_excluded_and_depleted() {
        let mut out = acc("out", Some(1), None);
        out.logged_in = Some(false);
        let list = [out, acc("self", Some(1), None), acc("habis", Some(100), Some(100))];
        assert_eq!(best_id(&list, "self"), None);
    }

    #[test]
    fn unknown_quota_ranks_after_known() {
        let mut unknown = acc("x", None, None);
        unknown.quota = None;
        let list = [unknown, acc("b", Some(90), None)];
        assert_eq!(best_id(&list, ""), Some("b".into()));
        assert_eq!(best_id(&list, "b"), Some("x".into()));
    }
}

//! Read-only projection of BetterClip account favorites. Never serialize it back as a snapshot.
use serde::{Deserialize, Serialize};
use std::cmp::Reverse;
use std::collections::{BTreeMap, HashSet};
use time::{OffsetDateTime, format_description::well_known::Rfc3339};

#[derive(Deserialize)]
struct Snapshot {
    version: u64,
    roots: Vec<String>,
    entries: BTreeMap<String, Entry>,
}

#[derive(Deserialize)]
struct Entry {
    format: u32,
    record: Record,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Record {
    id: String,
    #[serde(default)]
    kind: String,
    #[serde(default)]
    name: String,
    body_text: Option<String>,
    photo: Option<crate::sync::Image>,
    description: Option<String>,
    parent_id: Option<String>,
    #[serde(default)]
    is_folder: bool,
    #[serde(default)]
    children: Vec<String>,
    #[serde(default)]
    sub_index: i32,
    #[serde(default, deserialize_with = "date")]
    create_time: Option<OffsetDateTime>,
    #[serde(default, deserialize_with = "date")]
    update_time: Option<OffsetDateTime>,
}

fn date<'de, D: serde::Deserializer<'de>>(d: D) -> Result<Option<OffsetDateTime>, D::Error> {
    Ok(Option::<String>::deserialize(d)?.and_then(|s| OffsetDateTime::parse(&s, &Rfc3339).ok()))
}

#[derive(Serialize, Debug, PartialEq)]
pub struct Tab<'a> {
    pub id: &'a str,
    pub title: &'a str,
}

#[derive(Serialize, Debug)]
pub struct Row<'a> {
    pub id: &'a str,
    pub title: &'a str,
    pub kind: &'a str,
    /// Missing for non-text items. A command or its parameters must never become a paste.
    pub text: Option<&'a str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub photo: Option<&'a crate::sync::Image>,
}

/// Mobile library queries use the whole folder tree, independent of the IME's phrase tabs.
#[derive(Serialize)]
pub struct LibraryPage<'a> {
    pub total: usize,
    pub matched: usize,
    pub folders: Vec<Folder<'a>>,
    pub rows: Vec<Card<'a>>,
}

#[derive(Serialize)]
pub struct Folder<'a> {
    pub id: &'a str,
    pub title: &'a str,
    pub depth: usize,
}

#[derive(Serialize)]
pub struct Card<'a> {
    #[serde(flatten)]
    pub row: Row<'a>,
    pub category: &'static str,
    pub created: Option<i64>,
    pub folder: Option<&'a str>,
}

pub struct Favorites {
    pub version: u64,
    roots: Vec<String>,
    all: Vec<String>,
    items: BTreeMap<String, Record>,
}

impl Favorites {
    pub fn parse(json: &str) -> Result<Self, &'static str> {
        let snapshot: Snapshot = serde_json::from_str(json).map_err(|_| "invalid snapshot")?;
        if snapshot.entries.len() > 10_000 {
            return Err("too many favorites");
        }
        let mut items = BTreeMap::new();
        for (key, entry) in snapshot.entries {
            let item = entry.record;
            if entry.format != 1
                || item.id.is_empty()
                || key.strip_prefix("favor/") != Some(&item.id)
            {
                return Err("invalid favorite identity or format");
            }
            items.insert(item.id.clone(), item);
        }
        let mut roots = snapshot.roots;
        let mut seen = HashSet::new();
        roots.retain(|id| items.get(id).is_some_and(|r| r.is_folder) && seen.insert(id.clone()));
        let mut other_roots: Vec<_> = items
            .values()
            .filter(|r| {
                r.is_folder
                    && r.parent_id.as_deref().is_none_or(str::is_empty)
                    && !seen.contains(&r.id)
            })
            .collect();
        other_roots.sort_by_key(|r| (&r.name, &r.id));
        roots.extend(other_roots.into_iter().map(|r| r.id.clone()));

        // Explicit children (including references) take precedence over legacy parent-only edges.
        let mut legacy: Vec<_> = items
            .values()
            .filter_map(|r| {
                Some((
                    r.sub_index,
                    r.create_time,
                    r.id.clone(),
                    r.parent_id.clone()?,
                ))
            })
            .collect();
        legacy.sort_unstable();
        let mut edges = HashSet::new();
        for r in items.values_mut() {
            r.children
                .retain(|child| edges.insert((r.id.clone(), child.clone())));
        }
        for (_, _, id, parent) in legacy {
            if let Some(folder) = items.get_mut(&parent)
                && folder.is_folder
                && edges.insert((parent, id.clone()))
            {
                folder.children.push(id);
            }
        }
        let mut all: Vec<_> = items
            .values()
            .filter(|r| !r.is_folder)
            .map(|r| r.id.clone())
            .collect();
        all.sort_by_key(|id| {
            let r = &items[id];
            (Reverse(r.create_time), Reverse(r.update_time))
        }); // BTreeMap + stable sort preserves the desktop ID tie break.
        Ok(Self {
            version: snapshot.version,
            roots,
            all,
            items,
        })
    }

    pub fn default_source(&self) -> &str {
        self.roots
            .iter()
            .find(|id| self.items[*id].name == "常用语")
            .map_or("", String::as_str)
    }

    pub fn tabs(&self, source: &str) -> Vec<Tab<'_>> {
        let ids = if source.is_empty() {
            &self.roots
        } else if let Some(item) = self.items.get(source) {
            &item.children
        } else {
            return vec![];
        };
        ids.iter()
            .filter_map(|id| {
                let item = self.items.get(id)?;
                item.is_folder.then_some(Tab {
                    id,
                    title: &item.name,
                })
            })
            .collect()
    }

    pub fn rows(&self, group: &str, query: &str) -> Vec<Row<'_>> {
        let mut stack: Vec<_> = if group.is_empty() {
            self.all.iter().rev().collect()
        } else if let Some(folder) = self.items.get(group).filter(|r| r.is_folder) {
            folder.children.iter().rev().collect()
        } else {
            return vec![];
        };
        let q = query.trim().to_lowercase();
        let mut visited = HashSet::from([group]);
        let mut rows = Vec::new();
        while let Some(id) = stack.pop() {
            if !visited.insert(id.as_str()) {
                continue;
            }
            let Some(r) = self.items.get(id) else {
                continue;
            };
            if r.is_folder {
                stack.extend(r.children.iter().rev());
                continue;
            }
            let text = match r.kind.as_str() {
                "TextClipItem" | "LinkClipItem" | "HtmlClipItem" | "QQRichTextItem" => r
                    .body_text
                    .as_deref()
                    .filter(|s| !s.is_empty() && !s.contains('\0')),
                _ => None,
            };
            if q.is_empty()
                || [Some(r.name.as_str()), text, r.description.as_deref()]
                    .into_iter()
                    .flatten()
                    .any(|s| s.to_lowercase().contains(&q))
            {
                rows.push(Row {
                    id,
                    title: &r.name,
                    kind: &r.kind,
                    text,
                    photo: r.photo.as_ref(),
                });
            }
        }
        rows
    }

    pub fn page(&self, group: &str, query: &str, kind: &str, offset: usize) -> LibraryPage<'_> {
        let mut folders = Vec::new();
        if offset == 0 {
            let mut stack: Vec<_> = self.roots.iter().rev().map(|id| (id, 0)).collect();
            let mut seen = HashSet::new();
            while let Some((id, depth)) = stack.pop() {
                let Some(folder) = self.items.get(id) else {
                    continue;
                };
                if !folder.is_folder || !seen.insert(id) {
                    continue;
                }
                folders.push(Folder {
                    id,
                    title: &folder.name,
                    depth,
                });
                stack.extend(folder.children.iter().rev().map(|child| (child, depth + 1)));
            }
        }
        let mut matched = 0;
        let mut rows = Vec::new();
        for row in self.rows(group, query) {
            let category = match row.kind {
                "ImageClipItem" => "image",
                "LinkClipItem" => "link",
                _ if row.text.is_some() => "text",
                _ => "other",
            };
            if !kind.is_empty() && category != kind {
                continue;
            }
            matched += 1;
            if matched <= offset || rows.len() >= 48 {
                continue;
            }
            let item = &self.items[row.id];
            let parent = item
                .parent_id
                .as_ref()
                .and_then(|id| self.items.get(id))
                .filter(|r| r.is_folder);
            rows.push(Card {
                row,
                category,
                created: item
                    .create_time
                    .or(item.update_time)
                    .map(|v| v.unix_timestamp()),
                folder: parent.map(|r| r.name.as_str()),
            });
        }
        LibraryPage {
            total: self.all.len(),
            matched,
            folders,
            rows,
        }
    }
}

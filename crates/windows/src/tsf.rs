use std::{cell::Cell, rc::Rc};
use windows::{
    Win32::{Foundation::E_FAIL, System::Com::*, UI::TextServices::*},
    core::{Interface, Result, implement},
};

#[implement(ITfEditSession)]
struct Insert {
    context: ITfContext,
    text: Vec<u16>,
    verified: Rc<Cell<u32>>,
}

impl ITfEditSession_Impl for Insert_Impl {
    fn DoEditSession(&self, cookie: u32) -> Result<()> {
        let writer: ITfInsertAtSelection = self.context.cast()?;
        // The callback runs synchronously under the TSF write lock. The range and
        // edit cookie never leave this scope. No clipboard or synthetic keys.
        unsafe {
            let range = writer.InsertTextAtSelection(
                cookie,
                INSERT_TEXT_AT_SELECTION_FLAGS(0),
                &self.text,
            )?;
            let mut actual = vec![0; self.text.len() + 1];
            let mut count = 0;
            range.GetText(cookie, 0, &mut actual, &mut count)?;
            if actual.get(..count as usize) != Some(&self.text[..]) {
                return Err(E_FAIL.into());
            }
            self.verified.set(self.verified.get() + 1);
        }
        Ok(())
    }
}

fn run(manager: &ITfThreadMgr, client: u32, cases: &[String]) -> Result<()> {
    unsafe {
        let doc = manager.CreateDocumentMgr()?;
        let mut context = None;
        let mut cookie = 0;
        doc.CreateContext(client, 0, None, &mut context, &mut cookie)?;
        let context = context.ok_or(E_FAIL)?;
        doc.Push(&context)?;
        let result = cases.iter().try_for_each(|text| {
            let verified = Rc::new(Cell::new(0));
            let session: ITfEditSession = Insert {
                context: context.clone(),
                text: text.encode_utf16().collect(),
                verified: verified.clone(),
            }
            .into();
            context
                .RequestEditSession(client, &session, TF_ES_SYNC | TF_ES_READWRITE)?
                .ok()?;
            if verified.get() != 1 {
                return Err(E_FAIL.into());
            }
            Ok(())
        });
        doc.Pop(TF_POPF_ALL)?;
        result
    }
}

pub fn verify(cases: &[String]) -> Result<()> {
    // Only activate this STA. Never attach to an external window or change the
    // user's language profile. Release all COM references before uninitializing.
    unsafe {
        CoInitializeEx(None, COINIT_APARTMENTTHREADED).ok()?;
        let out = (|| {
            let manager: ITfThreadMgr =
                CoCreateInstance(&CLSID_TF_ThreadMgr, None, CLSCTX_INPROC_SERVER)?;
            let client = manager.Activate()?;
            let result = run(&manager, client, cases);
            manager.Deactivate()?;
            result
        })();
        CoUninitialize();
        out
    }
}

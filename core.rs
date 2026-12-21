#![feature(no_core,lang_items)]
#![no_core]
#![allow(internal_features)]
#[lang="pointee_sized"] pub trait PointeeSized {}
#[lang="meta_sized"] pub trait MetaSized: PointeeSized {}
#[lang="sized"] pub trait Sized: MetaSized {}
#[lang="copy"] pub trait Copy {}
impl Copy for i32 {}
#[no_mangle]
pub extern "C" fn Java_com_mototube_app_ui_MotoCore_budget(_:usize,_:usize,thermal:i32,cost:i32)->i32 {
    match (thermal,cost) {
        (3..,_) | (_,75..) => 200,
        (2,_) | (_,40..) => 125,
        (_,22..) => 83,
        _ => 66
    }
}
#[no_mangle]
pub extern "C" fn Java_com_mototube_app_ui_MotoCore_reactions(_:usize,_:usize,delta:i64)->i32 {
    match delta { ..=0=>0,1=>1,2=>2,3=>3,4=>4,_=>5 }
}
#[no_mangle]
pub extern "C" fn Java_com_mototube_app_ui_MotoCore_milestone(_:usize,_:usize,likes:i64,played:i32)->i32 {
    match (likes,played) { (50..,0)=>1,_=>0 }
}
#[no_mangle]
pub extern "C" fn Java_com_mototube_app_ui_MotoCore_voice(_:usize,_:usize,uk:i32,ru:i32,marker:i32,balance:i32)->i32 {
    match (uk,ru,marker,balance) {
        (1,_,_,_)=>2, (_,1,_,_)=>1, (_,_,1,_)=>2, (_,_,_,1..)=>1, _=>0
    }
}

impl Copy for i64 {}

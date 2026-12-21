// Copyright (c) 2026 Yiting Qiang
// SPDX-License-Identifier: MIT

pub enum Credentials {
        Password {
                username: String,
                password: String,
    },
                Token(String),
        None,
}

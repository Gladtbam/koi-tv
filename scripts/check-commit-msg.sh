#!/usr/bin/env bash
# 校验提交信息：Conventional Commits 格式，描述使用中文。
# 用法：scripts/check-commit-msg.sh <提交信息文件>
# 本地由 .githooks/commit-msg 调用，CI 中对 PR 的每个提交逐一调用。
set -euo pipefail

file="${1:?用法：$0 <提交信息文件>}"

# 标题 = 第一行非空、非注释的内容
header="$(grep -v '^#' "$file" | grep -m1 -v '^[[:space:]]*$' || true)"

exec perl -CSDA -e '
use utf8;
use strict;
use warnings;

my $header = $ARGV[0] // "";
my $types  = "feat|fix|docs|style|refactor|perf|test|build|ci|chore|revert";

# Git 自动生成的合并、回滚提交，以及 autosquash 用的临时提交，不做检查
exit 0 if $header =~ /^(?:Merge |Revert "|fixup! |squash! |amend! )/;

sub fail {
    my ($reason) = @_;
    print STDERR "提交信息不符合规范：$reason\n";
    print STDERR "  当前标题：$header\n" if length $header;
    print STDERR "  格式：<类型>(<范围>)?: <中文描述>，例如：feat(player): 接入 libass 字幕层\n";
    print STDERR "  类型：$types\n";
    print STDERR "  详见 CONTRIBUTING.md\n";
    exit 1;
}

fail("标题为空") unless length $header;
fail("标题超过 72 个字符") if length($header) > 72;

$header =~ /^(?:$types)(?:\([a-z0-9][a-z0-9\/-]*\))?!?: (\S.*)$/
    or fail("格式错误，或类型不在允许范围内（类型和范围须为小写，冒号后须有一个空格）");

my $description = $1;
fail("描述须使用中文") unless $description =~ /\p{Han}/;
fail("描述末尾不应有句号") if $description =~ /[。．.]$/;
' "$header"

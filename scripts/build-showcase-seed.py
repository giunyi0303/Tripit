#!/usr/bin/env python3
"""Build a reviewed, fictional showcase fixture from local public listing fields only.
Does not write to MySQL. Uses mysql in PATH or the standard macOS install location.
"""
import collections
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from urllib.parse import urlsplit
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PEOPLE = [
    ('minjun93', '김민준', 0), ('seoyeon97', '이서연', 1), ('jihoon95', '박지훈', 2),
    ('subin98', '최수빈', 3), ('haeun96', '정하은', 5), ('jiwoo94', '한지우', 9),
    ('seojun92', '윤서준', 10), ('daeun99', '임다은', 15),
    ('doyun91', '김도윤', 30), ('harin95', '이하린', 35),
]
REGIONS = ['GANGNEUNG', 'BUSAN', 'JEJU']
TYPES = ['STAY', 'EXPERIENCE', 'TICKET']
NAMES = {'GANGNEUNG': '강릉', 'BUSAN': '부산', 'JEJU': '제주'}


def quoted(value):
    if value is None:
        return 'NULL'
    if isinstance(value, (int, float)):
        return str(value)
    # Hex literals avoid sql_mode-dependent quote/backslash escaping.
    return "CONVERT(X'%s' USING utf8mb4)" % str(value).encode().hex()


def local_listings():
    config = {}
    for line in (ROOT / 'backend/.env').read_text().splitlines():
        if '=' in line and not line.lstrip().startswith('#'):
            key, value = line.split('=', 1)
            config[key.strip()] = value.strip()
    url = urlsplit(config['TRIPIT_DB_URL'].removeprefix('jdbc:'))
    if url.hostname not in ('localhost', '127.0.0.1'):
        raise RuntimeError('Source must be local MySQL')
    binary = shutil.which('mysql') or '/usr/local/mysql/bin/mysql'
    env = os.environ.copy()
    env['MYSQL_PWD'] = config['TRIPIT_DB_PASSWORD']
    query = """SELECT JSON_OBJECT('sourceId',id,'title',title,'type',type,'region',region,
    'region_name',region_name,'price',price,'original_price',original_price,'thumbnail_url',thumbnail_url,
    'capacity',capacity,'latitude',latitude,'longitude',longitude,'delivery_method',delivery_method,
    'duration_minutes',TIMESTAMPDIFF(MINUTE,usage_start_at,usage_end_at)) FROM products
    WHERE status='ON_SALE' AND thumbnail_url LIKE 'http%'
      AND region IN ('GANGNEUNG','BUSAN','JEJU') AND latitude IS NOT NULL AND longitude IS NOT NULL
    ORDER BY title,id DESC;"""
    result = subprocess.run([binary, '--protocol=TCP', '-h', url.hostname, '-P', str(url.port or 3306),
                             '-u', config['TRIPIT_DB_USERNAME'], '-N', '-B', '--raw',
                             '--default-character-set=utf8mb4', url.path.lstrip('/'), '-e', query],
                            env=env, text=True, capture_output=True, check=True)
    return [json.loads(line) for line in result.stdout.splitlines()]


def password_hashes():
    # Use the application's established encoder, without exporting any source password/hash.
    java = '''import org.springframework.security.crypto.factory.PasswordEncoderFactories;
public class ShowcasePasswords { public static void main(String[] args) {
var e=PasswordEncoderFactories.createDelegatingPasswordEncoder();
for(String p:new String[]{"1234","1111"}) { var hash=e.encode(p);
if(!e.matches(p,hash)) throw new AssertionError(); System.out.println(hash); }
}}'''
    with tempfile.TemporaryDirectory(prefix='tripit-showcase-') as directory:
        with zipfile.ZipFile(ROOT / 'backend/build/libs/tripit.jar') as jar:
            for name in jar.namelist():
                if name.startswith('BOOT-INF/lib/') and name.endswith('.jar'):
                    Path(directory, Path(name).name).write_bytes(jar.read(name))
        source = Path(directory, 'ShowcasePasswords.java')
        source.write_text(java)
        subprocess.run(['javac', '-cp', directory + '/*', '-d', directory, str(source)], check=True)
        result = subprocess.run(['java', '-cp', directory + ':' + directory + '/*', 'ShowcasePasswords'],
                                text=True, capture_output=True, check=True)
        return result.stdout.splitlines()


def main():
    pools = collections.defaultdict(list)
    for item in local_listings():
        pools[(item['region'], item['type'])].append(item)
    # Prefer distinct titles before selecting another date variant of the same listing.
    for key, pool in pools.items():
        seen = collections.Counter()
        ranked = []
        for item in pool:
            rank = seen[item['title']]
            seen[item['title']] += 1
            ranked.append((rank, item['title'], item['sourceId'], item))
        pools[key] = [value[-1] for value in sorted(ranked)]
    visible = []
    for seller in range(10):
        for region_index, region in enumerate(REGIONS):
            amounts = ([2, 1, 1] if (region_index + seller) % 3 != 2 else [1, 2, 1])
            for kind, count in zip(TYPES, amounts):
                for _ in range(count):
                    if not pools[(region, kind)]:
                        raise RuntimeError('Insufficient photo listings for ' + region + '/' + kind)
                    visible.append((seller, pools[(region, kind)].pop(0)))
    assert len(visible) == 120 and len({p['sourceId'] for _, p in visible}) == 120
    # Each completed transaction contributes one point to each of its two participants.
    remaining = [p[2] for p in PEOPLE]
    history = []
    while sum(remaining):
        ordered = sorted(range(10), key=lambda i: (-remaining[i], i))
        a, b = ordered[:2]
        assert remaining[b] > 0
        history.append((a, b))
        remaining[a] -= 1
        remaining[b] -= 1
    assert len(history) == 55
    seller_hash, admin_hash = password_hashes()
    sql = ['-- Fictional TripIt showcase: 10 sellers, 120 active photo listings, 55 completed fixtures.',
           '-- Explicit manual import only. No personal accounts, OAuth IDs, payment tokens or source password hashes.',
           '-- Adds rows only; aborts on reserved-ID/account collisions. Re-running does not reset live changes.',
           '-- Seller password: 1234. Requested demo administrator: admin / 1111.',
           "CREATE TEMPORARY TABLE tripit_showcase_assert (ok INT NOT NULL CHECK (ok=1));", 'START TRANSACTION;']
    def guard(condition):
        sql.append('INSERT INTO tripit_showcase_assert SELECT IF((' + condition + '),1,0);')
    def member(login, nickname, role, hashed):
        email = login + '@showcase.tripit.example'
        guard("NOT EXISTS (SELECT 1 FROM members WHERE (login_id=%s OR email=%s) AND NOT(login_id=%s AND email=%s AND member_role=%s AND status='ACTIVE'))" %
              tuple(map(quoted, [login, email, login, email, role])))
        values = ','.join(map(quoted, [login, hashed, email, nickname, role]))
        sql.append("INSERT INTO members(login_id,password_hash,email,nickname,member_role,status,created_at) SELECT %s,'ACTIVE',UTC_TIMESTAMP(6)-INTERVAL 90 DAY WHERE NOT EXISTS(SELECT 1 FROM members WHERE login_id=%s);" % (values, quoted(login)))
    for login, nickname, _ in PEOPLE:
        member(login, nickname, 'USER', seller_hash)
    member('admin', '트립잇 관리자', 'ADMIN', admin_hash)
    def member_id(index):
        return '(SELECT id FROM members WHERE login_id=%s)' % quoted(PEOPLE[index][0])
    def product(index, seller, item, completed=False):
        pid = 810000 + index
        guard('NOT EXISTS(SELECT 1 FROM products WHERE id=%d AND NOT(title=%s AND seller_id=%s))' %
              (pid, quoted(item['title']), member_id(seller)))
        day = -(60 - index % 40) if completed else 3 + (index // 10) % 18
        start = 'UTC_DATE()+INTERVAL %d DAY+INTERVAL 6 HOUR' % day
        minutes = max(60, int(item['duration_minutes']))
        # No stale local sale deadlines: all visible fixtures start in the future.
        end = '(' + start + ')+INTERVAL %d MINUTE' % minutes
        deadline = '(' + start + ')-INTERVAL 1 DAY'
        fields = ['title', 'type', 'region', 'region_name', 'price', 'original_price', 'capacity',
                  'latitude', 'longitude', 'thumbnail_url', 'delivery_method']
        values = ','.join(quoted(item[k]) for k in fields)
        fields += ['id', 'seller_id', 'usage_start_at', 'usage_end_at', 'sale_ends_at', 'status', 'created_at']
        values += ',%d,%s,%s,%s,%s,%s,UTC_TIMESTAMP(6)' % (pid, member_id(seller), start, end, deadline, quoted('SOLD' if completed else 'ON_SALE'))
        sql.append('INSERT INTO products(%s) SELECT %s WHERE NOT EXISTS(SELECT 1 FROM products WHERE id=%d);' % (','.join(fields), values, pid))
        return pid
    for i, (seller, item) in enumerate(visible, 1):
        product(i, seller, item)
    for i, (seller, buyer) in enumerate(history, 121):
        item = visible[(i-121) % 120][1]
        pid = product(i, seller, item, True)
        request_id = 820000 + i
        guard('NOT EXISTS(SELECT 1 FROM purchase_requests WHERE id=%d AND NOT(product_id=%d AND seller_id=%s AND buyer_id=%s))' %
              (request_id, pid, member_id(seller), member_id(buyer)))
        sql.append("INSERT INTO purchase_requests(id,product_id,buyer_id,seller_id,price_snapshot,status,created_at,updated_at,transferred_at,completed_at) SELECT %d,%d,%s,%s,%d,'COMPLETED',UTC_TIMESTAMP(6)-INTERVAL 70 DAY,UTC_TIMESTAMP(6)-INTERVAL 65 DAY,UTC_TIMESTAMP(6)-INTERVAL 66 DAY,UTC_TIMESTAMP(6)-INTERVAL 65 DAY WHERE NOT EXISTS(SELECT 1 FROM purchase_requests WHERE id=%d);" %
                   (request_id, pid, member_id(buyer), member_id(seller), item['price'], request_id))
    sql += ['COMMIT;', 'DROP TEMPORARY TABLE tripit_showcase_assert;']
    target = ROOT / 'backend/db/mysql-showcase-seed.sql'
    target.write_text('\n'.join(sql) + '\n')
    summary = ['# 시연 데이터 구성안', '', '실제 거래가 아닌 가상 회원·거래 이력이다. 원본 로컬 DB를 수정하지 않고 이전용 SQL로 준비했다.', '',
               '판매자 10명 + 관리자 1명. 판매 중 매물 120건(각 12건)과 등급 계산용 판매 완료 매물·거래 55건을 별도로 구성한다.',
               '사진은 로컬 매물의 한국관광공사 URL을 보존한다. 지역마다 40건이며, 각 판매자는 지역별 4건과 숙박 5건·체험 4건·입장권 3건을 보유한다.', '',
               '| 아이디 | 이름 | 단계 | 거래 점수 | 판매 중 | 강릉/부산/제주 |', '|---|---|---:|---:|---:|---|']
    for login, name, score in PEOPLE:
        tier = 4 if score >= 30 else 3 if score >= 10 else 2 if score >= 3 else 1
        summary.append('| %s | %s | %d | %d | 12 | 4 / 4 / 4 |' % (login, name, tier, score))
    summary += ['', '판매자 비밀번호: `1234`. 관리자: `admin / 1111` (트립잇 관리자).', '',
                '1단계 새싹 0~2점, 2단계 성장하는 3~9점, 3단계 믿음직한 10~29점, 4단계 든든한 30점 이상.', '',
                '운영 반영 전 기존 계정/예약 ID 충돌을 검사한다. 충돌하면 SQL이 중단되며 기존 계정은 덮어쓰지 않는다. 실제 토스 결제나 결제 키는 생성하지 않는다.',
                '이 파일은 bootstrap에 자동 연결되어 있지 않으며 아직 운영 DB에 반영하지 않았다. 빈 시연 DB에 스키마를 먼저 적용한 뒤 mysql-showcase-seed.sql을 명시적으로 실행한다.']
    (ROOT / 'deploy/showcase-plan.md').write_text('\n'.join(summary)+'\n')
    print('Prepared 120 active listings, 10 sellers, admin and 55 completed trust-tier fixtures; no source DB writes.')


if __name__ == '__main__':
    main()

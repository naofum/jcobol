# Copyright 2026 Naofumi Fukue
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

# NIST CCVS85 baseline used by .github/workflows/nist.yml.
# SuiteCommit is the nistcobol85 revision recorded for the 2026-12-01 run.
@{
    SuiteCommit = '272a401985c66dfca4302ff9bb037def167bc5f3'
    Modules = @(
        @{ Name = 'NC'; Pass = 4288; Total = 4299 }
        @{ Name = 'IF'; Pass = 732; Total = 732 }
        @{ Name = 'SM'; Pass = 290; Total = 294 }
        @{ Name = 'ST'; Pass = 274; Total = 274 }
        @{ Name = 'SQ'; Pass = 510; Total = 605 }
        @{ Name = 'RL'; Pass = 1827; Total = 1832 }
        @{ Name = 'IX'; Pass = 506; Total = 507 }
        @{ Name = 'SG'; Pass = 302; Total = 302 }
        @{ Name = 'DB'; Pass = 386; Total = 417 }
        @{ Name = 'OB'; Pass = 31; Total = 31 }
        @{ Name = 'RW'; Pass = 40; Total = 40 }
        @{ Name = 'IC'; Pass = 246; Total = 250 }
    )
}

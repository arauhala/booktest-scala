# A floor is a size or a share of the disk


| spelling   | means               | 
| ---------- | ------------------- | 
| 10G        | 10737418240 bytes   | 
| 512M       | 536870912 bytes     | 
| 2048K      | 2097152 bytes       | 
| 1T         | 1099511627776 bytes | 
| 1073741824 | 1073741824 bytes    | 
| 5%         | 5% of the disk      | 

[OK] '' is rejected
[OK] 'ten' is rejected
[OK] '-1G' is rejected
[OK] '120%' is rejected
[OK] '5X' is rejected
[OK] '99999999999T' is rejected
